package com.xnotes.format

class JsonPullException(message: String) : Exception(message)

class JsonPull(private val reader: JsonChars,val strict:Boolean=false,private val tokenLimit:Int=1_048_576) {

    constructor(text: String, strict: Boolean = false, tokenLimit: Int = 1_048_576) : this(StringChars(text), strict, tokenLimit)

    enum class Token { BEGIN_OBJECT, END_OBJECT, BEGIN_ARRAY, END_ARRAY, NAME, STRING, NUMBER, BOOLEAN, NULL, END_DOCUMENT }

    private val buf = CharArray(16 * 1024)
    private var pos = 0
    private var limit = 0
    private var eof = false
    private var consumedBeforeBuffer=0L
    val position:Long get()=consumedBeforeBuffer+pos

    private var stack = BooleanArray(32) // true = object, false = array
    private var had = BooleanArray(32) // container has parsed at least one entry
    private var depth = 0
    private var afterName = false
    private var rootConsumed = false
    private var peeked: Token? = null
    private val sb = StringBuilder()

    fun peek(): Token = peeked ?: doPeek().also { peeked = it }

    fun hasNext(): Boolean {
        val t = peek()
        return t != Token.END_OBJECT && t != Token.END_ARRAY && t != Token.END_DOCUMENT
    }

    fun beginObject() {
        expect(Token.BEGIN_OBJECT)
        pos++
        startValue()
        push(true)
    }

    fun endObject() {
        expect(Token.END_OBJECT)
        pos++
        depth--
    }

    fun beginArray() {
        expect(Token.BEGIN_ARRAY)
        pos++
        startValue()
        push(false)
    }

    fun endArray() {
        expect(Token.END_ARRAY)
        pos++
        depth--
    }

    fun nextName(): String {
        expect(Token.NAME)
        val name = readStringBody()
        skipWs()
        if (!ensure() || buf[pos] != ':') throw JsonPullException("Expected ':'")
        pos++
        afterName = true
        return name
    }

    fun nextString(): String {
        expect(Token.STRING)
        val s = readStringBody()
        startValue()
        return s
    }

    fun nextDouble(): Double {
        expect(Token.NUMBER)
        // Fast path: the number lies whole inside the buffer and is plain fixed point, which is
        // what every coordinate and pressure in a manifest is. Reading it straight out of the
        // buffer skips a String per number and the general parser behind it; a dense note holds
        // millions of them. Anything else (an exponent, a mantissa too long to stay exact, a
        // number straddling the buffer edge) falls through to the general path below.
        var i = pos
        while (i < limit && isNumberChar(buf[i])) i++
        if (!strict && i < limit) {
            val v = fixedPoint(pos, i)
            if (v != null) {
                pos = i
                startValue()
                return v
            }
        }
        val t = scanNumber()
        startValue()
        return try {
            t.toDouble()
        } catch (_: NumberFormatException) {
            throw JsonPullException("Malformed number")
        }
    }

    private fun fixedPoint(from: Int, to: Int): Double? {
        var i = from
        if (i >= to) return null
        var negative = false
        if (buf[i] == '-') {
            negative = true
            i++
        }
        var mantissa = 0L
        var digits = 0
        var decimals = -1
        while (i < to) {
            val c = buf[i]
            when {
                c in '0'..'9' -> {
                    if (digits >= 17) return null // past where a Long stays exact
                    mantissa = mantissa * 10 + (c - '0')
                    digits++
                    if (decimals >= 0) decimals++
                }
                c == '.' -> {
                    if (decimals >= 0) return null
                    decimals = 0
                }
                else -> return null // an exponent, a sign in the middle, anything unexpected
            }
            i++
        }
        if (digits == 0) return null
        if (mantissa > MAX_EXACT_MANTISSA) return null
        val k = if (decimals < 0) 0 else decimals
        if (k >= POW10.size) return null
        if (mantissa == 0L) return if (negative) -0.0 else 0.0
        val v = if (k == 0) mantissa.toDouble() else mantissa.toDouble() / POW10[k]
        return if (negative) -v else v
    }

    fun nextSample(out: DoubleArray): Int {
        expect(Token.BEGIN_ARRAY)
        for (i in out.indices) out[i] = Double.NaN
        val fast = if(strict) -1 else scanTuple(out)
        if (fast >= 0) {
            startValue()
            return fast
        }
        pos++ // what beginArray does after its own expect
        startValue()
        push(false)
        var n = 0
        while (hasNext()) {
            if (n >= out.size) {
                if (strict) throw JsonPullException("Too many stroke sample channels")
                skipValue()
                continue
            }
            // One value consumed per slot whatever its type, so a null cannot shift the rest along.
            if (strict && peek() != Token.NUMBER) throw JsonPullException("Expected numeric stroke sample")
            when (peek()) {
                Token.NUMBER -> out[n] = nextDouble()
                Token.STRING -> out[n] = nextString().toDoubleOrNull() ?: Double.NaN
                else -> skipValue()
            }
            n++
        }
        endArray()
        return n
    }

    private fun scanTuple(out: DoubleArray): Int {
        var i = pos
        if (i >= limit || buf[i] != '[') return -1
        i++
        var n = 0
        while (true) {
            if (i >= limit) return -1
            var c = buf[i]
            if (c == ']') {
                pos = i + 1
                return n
            }
            if (n > 0) {
                if (c != ',') return -1
                i++
                if (i >= limit) return -1
                c = buf[i]
            }
            if (n >= out.size) return -1
            val start = i
            while (i < limit && isNumberChar(buf[i])) i++
            if (i >= limit || i == start) return -1 // ran off the buffer, or was not a number
            out[n++] = fixedPoint(start, i) ?: return -1
        }
    }

    fun nextInt(): Int {
        expect(Token.NUMBER)
        val t = scanNumber()
        startValue()
        if(strict) return t.toIntOrNull() ?: throw JsonPullException("Expected an integer")
        return t.toIntOrNull() ?: try {
            t.toDouble().toInt()
        } catch (_: NumberFormatException) {
            throw JsonPullException("Malformed number")
        }
    }

    fun nextNumberLiteral():String {
        expect(Token.NUMBER)
        val value=scanNumber()
        startValue()
        return value
    }

    fun nextBoolean(): Boolean {
        expect(Token.BOOLEAN)
        val v = buf[pos] == 't'
        literal(if (v) "true" else "false")
        startValue()
        return v
    }

    fun nextNull() {
        expect(Token.NULL)
        literal("null")
        startValue()
    }

    fun skipValue() {
        when (peek()) {
            Token.BEGIN_OBJECT -> {
                beginObject()
                while (hasNext()) {
                    nextName()
                    skipValue()
                }
                endObject()
            }
            Token.BEGIN_ARRAY -> {
                beginArray()
                while (hasNext()) skipValue()
                endArray()
            }
            Token.STRING -> nextString()
            Token.NUMBER -> {
                expect(Token.NUMBER)
                scanNumber()
                startValue()
            }
            Token.BOOLEAN -> nextBoolean()
            Token.NULL -> nextNull()
            Token.NAME -> {
                nextName()
                skipValue()
            }
            else -> throw JsonPullException("Nothing to skip")
        }
    }

    private fun expect(t: Token) {
        if (peek() != t) throw JsonPullException("Expected $t but was $peeked")
        peeked = null
    }

    private fun literal(text: String) {
        for (c in text) {
            if (!ensure() || buf[pos] != c) throw JsonPullException("Malformed literal")
            pos++
        }
    }

    private fun startValue() {
        if (depth > 0) {
            had[depth - 1] = true
            afterName = false
        } else {
            rootConsumed = true
        }
    }

    private fun push(isObject: Boolean) {
        if(strict && depth>=256) throw JsonPullException("JSON nesting limit exceeded")
        if (depth == stack.size) {
            stack = stack.copyOf(depth * 2)
            had = had.copyOf(depth * 2)
        }
        stack[depth] = isObject
        had[depth] = false
        depth++
    }

    private fun doPeek(): Token {
        skipWs()
        if (depth == 0) {
            if(strict && rootConsumed && ensure()) throw JsonPullException("Trailing JSON content")
            if (rootConsumed || !ensure()) return Token.END_DOCUMENT
            return valueTokenAt(buf[pos])
        }
        if (!ensure()) throw JsonPullException("Unexpected end of input")
        val inObject = stack[depth - 1]
        if (inObject && !afterName) {
            var c = buf[pos]
            if (c == '}') return Token.END_OBJECT
            if (had[depth - 1]) {
                if (c != ',') throw JsonPullException("Expected ','")
                pos++
                skipWs()
                if (!ensure()) throw JsonPullException("Unexpected end of input")
                c = buf[pos]
                if (c == '}') throw JsonPullException("Trailing comma")
            }
            if (c != '"') throw JsonPullException("Expected a name")
            return Token.NAME
        }
        if (!inObject) {
            var c = buf[pos]
            if (c == ']') return Token.END_ARRAY
            if (had[depth - 1]) {
                if (c != ',') throw JsonPullException("Expected ','")
                pos++
                skipWs()
                if (!ensure()) throw JsonPullException("Unexpected end of input")
                c = buf[pos]
                if (c == ']') throw JsonPullException("Trailing comma")
            }
            return valueTokenAt(c)
        }
        return valueTokenAt(buf[pos])
    }

    private fun valueTokenAt(c: Char): Token = when {
        c == '{' -> Token.BEGIN_OBJECT
        c == '[' -> Token.BEGIN_ARRAY
        c == '"' -> Token.STRING
        c == 't' || c == 'f' -> Token.BOOLEAN
        c == 'n' -> Token.NULL
        c == '-' || c in '0'..'9' -> Token.NUMBER
        else -> throw JsonPullException("Unexpected character '$c'")
    }

    private fun readStringBody(): String {
        pos++
        sb.setLength(0)
        while (true) {
            var i = pos
            while (i < limit) {
                val c = buf[i]
                if(strict && c<' ') throw JsonPullException("Unescaped control character")
                if (c == '"' || c == '\\') break
                i++
            }
            sb.appendRange(buf, pos, i)
            checkTokenLimit()
            pos = i
            if (pos < limit) {
                if (buf[pos] == '"') {
                    pos++
                    return sb.toString()
                }
                pos++
                sb.append(readEscape())
                checkTokenLimit()
            } else if (!ensure()) {
                throw JsonPullException("Unterminated string")
            }
        }
    }

    private fun readEscape(): Char {
        val c = readChar()
        return when (c) {
            '"', '\\', '/' -> c
            'b' -> '\b'
            'f' -> '\u000C'
            'n' -> '\n'
            'r' -> '\r'
            't' -> '\t'
            'u' -> {
                var v = 0
                repeat(4) {
                    val h = readChar()
                    v = (v shl 4) or when (h) {
                        in '0'..'9' -> h - '0'
                        in 'a'..'f' -> h - 'a' + 10
                        in 'A'..'F' -> h - 'A' + 10
                        else -> throw JsonPullException("Malformed \\u escape")
                    }
                }
                v.toChar()
            }
            else -> throw JsonPullException("Malformed escape")
        }
    }

    private fun scanNumber(): String {
        sb.setLength(0)
        while (true) {
            var i = pos
            while (i < limit && isNumberChar(buf[i])) i++
            sb.appendRange(buf, pos, i)
            checkTokenLimit()
            pos = i
            if (i < limit || !ensure()) break
        }
        if (sb.isEmpty()) throw JsonPullException("Malformed number")
        val literal=sb.toString()
        if(strict && !JSON_NUMBER.matches(literal)) throw JsonPullException("Malformed JSON number")
        return literal
    }
    private fun checkTokenLimit() {
        if(strict && sb.length>tokenLimit) throw JsonPullException("JSON token limit exceeded")
    }

    private companion object {
        private const val MAX_EXACT_MANTISSA = 9007199254740992L

        private val POW10 = DoubleArray(23) { "1e$it".toDouble() }
        private val JSON_NUMBER=Regex("-?(?:0|[1-9][0-9]*)(?:\\.[0-9]+)?(?:[eE][+-]?[0-9]+)?")
    }

    private fun isNumberChar(c: Char): Boolean =
        c in '0'..'9' || c == '-' || c == '+' || c == '.' || c == 'e' || c == 'E'

    private fun readChar(): Char {
        if (!ensure()) throw JsonPullException("Unexpected end of input")
        return buf[pos++]
    }

    private fun skipWs() {
        while (ensure()) {
            val c = buf[pos]
            if (c == ' ' || c == '\n' || c == '\r' || c == '\t') pos++ else return
        }
    }

    private fun ensure(): Boolean {
        if (pos < limit) return true
        if (eof) return false
        consumedBeforeBuffer+=pos
        var n = reader.read(buf)
        while (n == 0) n = reader.read(buf)
        pos = 0
        if (n < 0) {
            limit = 0
            eof = true
            return false
        }
        limit = n
        return true
    }
}
