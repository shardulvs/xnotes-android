package com.xnotes.platform

import org.commonmark.ext.autolink.AutolinkExtension
import org.commonmark.ext.gfm.strikethrough.StrikethroughExtension
import org.commonmark.ext.gfm.tables.TablesExtension
import org.commonmark.ext.task.list.items.TaskListItemsExtension
import org.commonmark.parser.Parser
import org.commonmark.renderer.html.HtmlRenderer
import org.xmlpull.v1.XmlPullParser
import java.util.Base64

/** One HTML body per file kind, for a WebView whose scripts need the page nonce (CSP).
 * Office files are read entry by entry through [ZipRead]. Nothing is written back. */
object ReaderHtml {

    private val MATH_FENCE = Regex("^\\s{0,3}\\\$\\\$\\s*$")

    /** The "$" span opening at [at], as its closing offset and whether it is the doubled display form, or null. */
    private fun mathSpan(text: String, at: Int): Pair<Int, Boolean>? {
        val display = text.startsWith("$$", at)
        val marker = if (display) "$$" else "$"
        val from = at + marker.length
        if (from >= text.length) return null
        val close = text.indexOf(marker, from)
        if (close < from + 1) return null
        // "$x$" and "$ x $" are maths, "$5 and $10" is money.
        if (text[from].isWhitespace() != text[close - 1].isWhitespace()) return null
        if (text.substring(from, close).isBlank()) return null
        if (!display && close + 1 < text.length && text[close + 1] == '$') return null
        return close to display
    }
    /** Reads a ZIP entry by path, or null when it is absent. */
    fun interface ZipRead { fun read(path: String): ByteArray? }

    /** Office XML is read with prefixed names (w:p, r:id), which the converters match on. */
    fun newParser(): XmlPullParser =
        android.util.Xml.newPullParser().apply { setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false) }

    /** Where a book's pictures are asked for by the page, the path in the book following; the reader serves them. */
    const val BOOK_IMAGES = "https://book.local/"

    /** Link scheme for Obsidian [[wikilinks]]; the reader resolves the target by file name. */
    const val WIKI_SCHEME = "nnotes-wiki"

    /** The few words the converters print, supplied from string resources. */
    class Labels(
        val slide: (Int, Int) -> String = { n, total -> "Slide $n of $total" },
        val notes: String = "Notes",
        val truncatedRows: (Int) -> String = { "Showing the first $it rows." },
        val truncatedCells: (Int, Int) -> String = { r, c -> "Showing the first $r rows and $c columns of this sheet." },
        val image: String = "image",
        val empty: String = "This file is empty.",
    )

    /** The app theme's colours as CSS hex: page, body text, secondary text, links/accents, raised surfaces and rules. */
    class Colors(val background: String, val text: String, val muted: String, val accent: String, val surface: String, val border: String)

    private const val MAX_CSV_ROWS = 10_000
    internal const val MAX_IMAGE_BYTES = 6 * 1024 * 1024
    internal const val MAX_IMAGE_TOTAL = 40 * 1024 * 1024

    // --- page shell ---

    /** How the reader dresses a file beyond its colours: what is behind it, tints for a document's pages and pictures, and the paper a book is printed on. */
    class Look(val around: String, val docFilter: String = "", val imageFilter: String = "", val paperLook: String = "", val docPaper: Boolean = false)

    /** [body] as the reader shows it in [view], cut to [paper] ("w h top right bottom left" in cm, or "screen") unless it has its own page. */
    fun readerPage(body: String, c: Colors, view: String, paper: String, nonce: String, look: Look, wide: Boolean = false, smooth: Boolean = true): String {
        val attrs = " class=\"$view\" data-view=\"$view\" data-paper=\"$paper\"${if (smooth) " data-smooth" else ""}"
        val script = "<script nonce=\"$nonce\">$PAGER_JS</script>"
        return if (view == "scroll" || view == "slides") shell(body + script, c, wide, "", attrs, nonce, look = look)
        else shell("<div id=\"src\">${balanced(body)}</div><div id=\"pages\"></div>$script", c, true, pagesCss(c), attrs, nonce, minScale = true, look = look)
    }

    private val tagToken = Regex("<!--.*?-->|<(/?)([a-zA-Z][\\w:-]*)[^>]*>", RegexOption.DOT_MATCHES_ALL)
    internal val voidTags = setOf("area", "base", "br", "col", "embed", "hr", "img", "input", "link", "meta", "source", "track", "wbr")

    /** Drops end tags with nothing open and closes the rest. Broken HTML then never closes
     * the page's own #src early. */
    internal fun balanced(html: String): String {
        val open = ArrayList<String>()
        val out = StringBuilder(html.length + 64)
        var last = 0
        for (m in tagToken.findAll(html)) {
            val name = m.groupValues[2].lowercase()
            if (name.isEmpty() || name in voidTags || m.value.endsWith("/>")) continue
            if (m.groupValues[1].isEmpty()) { open += name; continue }
            val at = open.lastIndexOf(name)
            out.append(html, last, m.range.first)
            if (at >= 0) { out.append(m.value); while (open.size > at) open.removeAt(open.lastIndex) }
            last = m.range.last + 1
        }
        out.append(html, last, html.length)
        for (i in open.indices.reversed()) out.append("</").append(open[i]).append('>')
        return out.toString()
    }

    /** A heading the reader's contents lists: the [part] it is in, its [index] among that part's h1 to h3, its [level] and [title]. */
    class PartHeading(val part: Int, val index: Int, val level: Int, val title: String)

    private val headingTag = Regex("<h([1-3])\\b[^>]*>(.*?)</h\\1\\s*>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))

    /** Every h1 to h3 of [parts], in order, as the page script finds them (R.heading). */
    fun headings(parts: List<String>): List<PartHeading> = parts.flatMapIndexed { part, html ->
        headingTag.findAll(html).mapIndexedNotNull { i, m ->
            plainText(m.groupValues[2]).trim().replace(Regex("\\s+"), " ").takeIf { it.isNotEmpty() }?.let { PartHeading(part, i, m.groupValues[1].toInt(), it) }
        }.toList()
    }

    // shortcut: Latin-1 and common punctuation only, not every HTML5 name; add more if a real file shows one raw.
    private val entityNames = mapOf(
        "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to "\u00a0", "emsp" to "\u2003", "ensp" to "\u2002",
        "thinsp" to "\u2009", "mdash" to "\u2014", "ndash" to "\u2013", "hellip" to "\u2026", "lsquo" to "\u2018", "rsquo" to "\u2019",
        "ldquo" to "\u201c", "rdquo" to "\u201d", "copy" to "\u00a9", "reg" to "\u00ae", "trade" to "\u2122", "shy" to "\u00ad",
        "euro" to "\u20ac", "bull" to "\u2022", "laquo" to "\u00ab", "raquo" to "\u00bb", "sbquo" to "\u201a", "bdquo" to "\u201e",
    ) + ("nbsp iexcl cent pound curren yen brvbar sect uml copy ordf laquo not shy reg macr deg plusmn sup2 sup3 acute micro para middot " +
        "cedil sup1 ordm raquo frac14 frac12 frac34 iquest Agrave Aacute Acirc Atilde Auml Aring AElig Ccedil Egrave Eacute Ecirc Euml Igrave " +
        "Iacute Icirc Iuml ETH Ntilde Ograve Oacute Ocirc Otilde Ouml times Oslash Ugrave Uacute Ucirc Uuml Yacute THORN szlig agrave aacute " +
        "acirc atilde auml aring aelig ccedil egrave eacute ecirc euml igrave iacute icirc iuml eth ntilde ograve oacute ocirc otilde ouml " +
        "divide oslash ugrave uacute ucirc uuml yacute thorn yuml").split(' ').mapIndexed { i, n -> n to (160 + i).toChar().toString() }

    /** [html]'s text as the page shows it: tags dropped, entities read. */
    fun plainText(html: String): String = html.replace(Regex("<[^>]*>"), "").replace(Regex("&(#x[0-9a-fA-F]+|#[0-9]+|[a-zA-Z]+);")) { m ->
        val e = m.groupValues[1]
        when {
            e.startsWith("#x") || e.startsWith("#X") -> e.substring(2).toIntOrNull(16)?.takeIf(Character::isValidCodePoint)?.let { String(Character.toChars(it)) }
            e.startsWith("#") -> e.substring(1).toIntOrNull()?.takeIf(Character::isValidCodePoint)?.let { String(Character.toChars(it)) }
            else -> entityNames[e]
        } ?: m.value
    }

    /** A match of a search: the [part] it is in, which match it is there ([nth], as R.find counts) and its context. */
    class PartHit(val part: Int, val nth: Int, val before: String, val match: String, val after: String)

    /** Every match of [query] in [parts], ignoring case, up to [max]. */
    fun search(parts: List<String>, query: String, max: Int = 500): List<PartHit> {
        val q = query.lowercase()
        if (q.isBlank()) return emptyList()
        val hits = ArrayList<PartHit>()
        for ((part, html) in parts.withIndex()) {
            val text = plainText(html)
            // Per char, so the match's place in low is its place in text too.
            val low = String(CharArray(text.length) { text[it].lowercaseChar() })
            var at = low.indexOf(q)
            var nth = 0
            while (at >= 0) {
                fun clip(s: String) = s.replace(Regex("\\s+"), " ")
                hits += PartHit(part, nth++, clip(text.substring((at - 40).coerceAtLeast(0), at)).trimStart(), text.substring(at, at + q.length), clip(text.substring(at + q.length, (at + q.length + 60).coerceAtMost(text.length))).trimEnd())
                if (hits.size >= max) return hits
                at = low.indexOf(q, at + 1)
            }
        }
        return hits
    }

    /** A grain of paper fibres drawn by the page itself, grey so it shows on light and dark alike. */
    private const val GRAIN = "url(\"data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' width='180' height='180'%3E%3Cfilter id='n'%3E%3CfeTurbulence type='fractalNoise' baseFrequency='.85' numOctaves='3' stitchTiles='stitch'/%3E%3CfeColorMatrix values='0 0 0 0 .5 0 0 0 0 .5 0 0 0 0 .5 0 0 0 .09 0'/%3E%3C/filter%3E%3Crect width='100%25' height='100%25' filter='url(%23n)'/%3E%3C/svg%3E\")"

    /** The CSS backgrounds of a paper look: "grain", "old" (yellowed, darker to the edges) or plain. */
    fun paperLookCss(look: String): String = when (look) {
        "grain" -> GRAIN
        "old" -> "radial-gradient(ellipse at center,rgba(0,0,0,0) 55%,rgba(110,75,20,.22)),linear-gradient(rgba(190,145,60,.10),rgba(190,145,60,.10)),$GRAIN"
        else -> ""
    }

    /** [body] cut into parts of about [max] characters at chapter, slide or paragraph ends, since a whole book takes the WebView minutes to lay out. */
    fun pageChunks(body: String, max: Int = 100_000, longest: Int = max): List<String> {
        // A document's parts each keep its page and look.
        Regex("^<article class=\"doc\"[^>]*>").find(body)?.takeIf { body.endsWith("</article>") }?.let { open ->
            return pageChunks(body.substring(open.range.last + 1, body.length - "</article>".length), max, longest).map { open.value + it + "</article>" }
        }
        val parts = ArrayList<String>()
        val pending = StringBuilder()
        var pendingWeight = 0
        // Short chapters and slides share a part; a long one is cut after a paragraph.
        for (section in body.split(Regex("(?=<section class=\"(?:chapter|slide)\")"))) {
            if (section.isBlank()) continue
            // A slide is drawn whole, so only flowing text is cut.
            for (piece in if (section.startsWith("<section class=\"slide\"")) listOf(section) else cutLong(section, longest)) {
                val weight = textWeight(piece)
                if (pending.isNotEmpty() && pendingWeight + weight > max) { parts += pending.toString(); pending.clear(); pendingWeight = 0 }
                pending.append(piece)
                pendingWeight += weight
            }
        }
        if (pending.isNotEmpty()) parts += pending.toString()
        return parts.ifEmpty { listOf(body) }
    }

    private fun cutLong(html: String, max: Int): List<String> {
        val out = ArrayList<String>()
        // Only what is more than [max] from where the piece starts is cut, so no small tail is left alone.
        var left = textWeight(html)
        var start = 0
        var weighed = 0
        var weight = 0
        var depth = 0
        for (m in tagToken.findAll(html)) {
            if (left <= max) break
            val name = m.groupValues[2].lowercase()
            val closing = m.groupValues[1].isNotEmpty()
            if (name in boxTags) { depth += if (closing) -1 else 1; continue }
            // Only a paragraph outside any table, list or quote ends a piece, so none is split between parts.
            if (!closing || name != "p" || depth > 0) continue
            val end = m.range.first
            val cut = m.range.last + 1
            if (cut >= html.length) break
            // A paragraph ending at or past [max] ends the piece.
            weight += textWeight(html.subSequence(weighed, end))
            weighed = end
            if (weight >= max) { out += html.substring(start, cut); start = cut; left -= weight; weight = 0 }
        }
        out += html.substring(start)
        return out
    }

    private val boxTags = setOf("table", "ul", "ol", "dl", "blockquote")

    private val dataUri = Regex("data:[^\"')\\s]+")

    /** [html]'s length without its pictures' data. */
    private fun textWeight(html: CharSequence): Int = html.length - dataUri.findAll(html).sumOf { it.value.length }

    private fun pagesCss(c: Colors) = """
        body{max-width:none;margin:0;padding:0;overflow-wrap:break-word;background:transparent}
        #src{display:none}
        #pages{display:flex;flex-direction:column;align-items:center;gap:16px;width:max-content;min-width:100%}
        .page{box-sizing:border-box;flex:none;overflow:hidden;background-color:${c.background};box-shadow:0 1px 5px rgba(0,0,0,.4)}
        .page:has(> .doc){background:#fff}
        .page > .content{height:100%;overflow:hidden;width:auto!important;max-width:none!important;padding:0!important;margin:0!important;box-shadow:none!important}
        .page > .content > :first-child{margin-top:0}
        .page img{max-width:100%;object-fit:contain}
        .page pre{white-space:pre-wrap;overflow:visible}
        .page table{display:table;overflow:visible}
        body.horizontal #pages,body.single #pages,body.double #pages,body.cover #pages{flex-direction:row;align-items:center;min-width:0}
        body.single #pages,body.double #pages,body.cover #pages{gap:0}
        .spread{display:flex;flex:none;gap:12px;box-sizing:border-box;overflow:auto;overscroll-behavior:contain}
        .spread>.page{margin:auto 0}.spread>.page:first-child{margin-left:auto}.spread>.page:last-child{margin-right:auto}
        body.horizontal #pages{box-sizing:border-box}
    """.trimIndent()

    // Splits the content into fixed-size pages and reports "count|page" through the title, adding
    // "|edge|n" when a turn runs past an end. The app drives it through R.
    private val PAGER_JS = """
        (function(){
        var b=document.body,de=document.documentElement,src=document.getElementById('src'),out=document.getElementById('pages');
        var view=b.getAttribute('data-view'),smooth=b.hasAttribute('data-smooth'),cm=96/2.54;
        var flowing=view==='scroll'||view==='slides',paired=view==='double'||view==='cover',whole=view==='single'||paired;
        // The app's side panel lies over the left [inset] px, which the page leaves free (R.inset).
        var inset=+(b.getAttribute('data-inset')||0),first=+(b.getAttribute('data-first')||0),ran=false;de.style.paddingLeft=inset+'px';
        var doc=src&&src.querySelector('article.doc'),spec=(doc&&doc.getAttribute('data-page'))||b.getAttribute('data-paper')||'screen',W,H,M;
        if(spec==='screen'){W=de.clientWidth-inset;H=de.clientHeight;M=[76,22,84,22];}
        else{var v=spec.split(' ').map(Number);W=v[0]*cm;H=v[1]*cm;M=v.slice(2).map(function(x){return x*cm;});}
        var c,stack=[],placed=0,pages=[],spreads=0,edges=0,cur=0,frac=0;
        function newPage(){
          var p=document.createElement('div');p.className='page';
          p.style.cssText='width:'+W+'px;height:'+H+'px;padding:'+M.join('px ')+'px';
          c=doc?doc.cloneNode(false):document.createElement('div');c.removeAttribute('data-page');c.classList.add('content');
          p.appendChild(c);out.appendChild(p);pages.push(p);placed=0;
          var parent=c;for(var i=0;i<stack.length;i++){var k=stack[i].o.cloneNode(false);k.removeAttribute('id');parent.appendChild(k);stack[i].k=k;parent=k;}
        }
        function target(){return stack.length?stack[stack.length-1].k:c;}
        function over(){return c.scrollHeight>c.clientHeight+1;}
        // Text blocks are cut by words, things like pictures and table rows never; any other box (a book's
        // wrapping divs, spans) is opened and its children flowed, so nothing is left clipped on one page.
        var TEXT=/^(P|LI|H[1-6]|PRE|BLOCKQUOTE|DD|DT|TD)$/,WHOLE=/^(IMG|SVG|TR|HR|BR|IFRAME|PICTURE|VIDEO|MATH)$/i;
        // A generator, so the cutting gives way to drawing between slices (see run).
        function* flow(n){
          var t=target();t.appendChild(n);
          // Blank space between blocks never starts a page of its own.
          if(n.nodeType===3&&!n.data.trim())return;
          if(!over()){if(n.nodeType===1||n.textContent.trim())placed++;yield;return;}
          t.removeChild(n);
          var el=n.nodeType===1;
          if(el&&!TEXT.test(n.tagName)&&!WHOLE.test(n.tagName)&&(n.childNodes.length>1||n.children.length===1)){
            var k=n.cloneNode(false);t.appendChild(k);stack.push({o:n,k:k});
            var kids=Array.prototype.slice.call(n.childNodes);for(var i=0;i<kids.length;i++)yield* flow(kids[i]);
            stack.pop();return;
          }
          if(placed>0){newPage();yield* flow(n);return;}
          // Bare text too long for a page is cut like a paragraph.
          if(!el){var s=document.createElement('span');s.appendChild(n);n=s;}
          if(!WHOLE.test(n.tagName)&&(yield* cut(n)))return;
          target().appendChild(n);placed++;yield;
        }
        // The last break in [el] whose text above still fits the page: after a space, or with [any] after any character (text without spaces).
        function lastFit(el,limit,any){
          var w=document.createTreeWalker(el,NodeFilter.SHOW_TEXT),pts=[],n,k;
          while((n=w.nextNode()))for(var i=0;i<n.data.length;i++){k=n.data.charCodeAt(i);if(any?(k<0xD800||k>0xDBFF):k===32)pts.push([n,i+1]);}
          var r=document.createRange(),lo=0,hi=pts.length-1,best=-1;
          while(lo<=hi){var m=(lo+hi)>>1;r.setStart(el,0);r.setEnd(pts[m][0],pts[m][1]);var rs=r.getClientRects(),bot=rs.length?rs[rs.length-1].bottom:0;if(bot<=limit){best=m;lo=m+1;}else hi=m-1;}
          return best<0?null:pts[best];
        }
        // Splits a block too tall for an empty page after the last word that still fits; the rest is marked as a continuation.
        function* cut(el){
          target().appendChild(el);
          var limit=c.getBoundingClientRect().top+c.clientHeight,at=lastFit(el,limit,false)||lastFit(el,limit,true);
          if(!at){el.parentNode.removeChild(el);return false;}
          var r=document.createRange();r.setStart(at[0],at[1]);r.setEndAfter(el.lastChild);
          var k=el.cloneNode(false);k.removeAttribute('id');k.classList.add('r-cont');k.appendChild(r.extractContents());k.style.textIndent='0';
          placed++;newPage();yield* flow(k);return true;
        }
        // Which spread a page is on and the first page of a spread: single, pairs, or the cover alone then pairs.
        // A part after the first starts on the file's page [first], so its spreads pair up as the whole file's do.
        function sg(i){return view==='single'?i:view==='double'?Math.floor(i/2):(i===0?0:Math.floor((i+1)/2));}
        function fg(s){return view==='single'?s:view==='double'?2*s:(s===0?0:2*s-1);}
        function spreadOf(i){return sg(first+i)-sg(first);}
        function firstOf(s){return Math.max(0,fg(s+sg(first))-first);}
        // The pages' zoom: 'auto' as the view fits them, 'page', 'width', 'height', or a scale of CSS px.
        var z=1,zp=1,zs=b.getAttribute('data-zoom')||'auto',vw=de.clientWidth-inset,vh=de.clientHeight;
        function fit(){
          vw=de.clientWidth-inset;vh=de.clientHeight;
          var per=paired?2:1,zw=view==='vertical'?(vw-24)/W:view==='horizontal'?(vw-32)/W:(vw-24-(per-1)*12)/(per*W),zh=(vh-160)/H;
          zp=Math.min(zw,zh);
          z=zs==='page'?zp:zs==='width'?zw:zs==='height'?zh:zs!=='auto'?+zs:view==='vertical'?Math.min(1,zw):view==='horizontal'?Math.min(1,zh):zp;
          out.style.zoom=z;
          if(view==='vertical')out.style.padding=(76/z)+'px 0 '+(84/z)+'px';
          else if(view==='horizontal'){out.style.height=Math.max(vh/z,H+160/z)+'px';out.style.padding=(76/z)+'px '+(16/z)+'px '+(84/z)+'px';}
          else Array.prototype.forEach.call(out.children,function(s){s.style.width=(vw/z)+'px';s.style.height=(vh/z)+'px';s.style.padding=(76/z)+'px 0 '+(84/z)+'px';});
        }
        function at(){
          if(!pages.length)return 0;
          if(whole)return firstOf(Math.max(0,Math.min(spreads-1,Math.round(scrollX/vw))));
          // The last page starting before the middle of the screen; slides differ in height.
          var x=view==='horizontal',mid=x?inset+vw/2:vh/2,lo=0,hi=pages.length-1;
          while(lo<hi){var m=(lo+hi+1)>>1,r=pages[m].getBoundingClientRect();if((x?r.left:r.top)<=mid)lo=m;else hi=m-1;}
          return lo;
        }
        function report(){if(!pages.length)return;cur=at();var t=pages.length+'|'+cur;if(document.title.split('|').slice(0,2).join('|')!==t)document.title=t;}
        function go(i,anim){
          if(!pages.length)return;
          i=Math.max(0,Math.min(pages.length-1,i));
          if(whole)scrollTo({left:spreadOf(i)*vw,top:0,behavior:anim&&smooth?'smooth':'instant'});
          else{var r=pages[i].getBoundingClientRect();if(view==='horizontal')scrollTo(r.left+scrollX-16-inset,scrollY);else scrollTo(scrollX,r.top+scrollY-76);}
          report();
        }
        // Turns [d] spreads on from page [p] (the page in view when left out), or reports running past an end.
        function turn(d,p){
          // While the part is still being cut there is nothing to turn to, and no end to run past.
          if(!ran)return;
          var from=p==null?at():p,s=whole?spreadOf(from)+d:from+d,last=whole?spreads-1:pages.length-1;
          if(s<0||s>last){document.title=pages.length+'|'+at()+'|'+d+'|'+(++edges);return;}
          go(whole?firstOf(s):s,true);
        }
        function reveal(el){
          if(!el)return;
          var holder=el.closest(view==='slides'?'section.slide':'.page');
          if(holder&&pages.indexOf(holder)>=0){go(pages.indexOf(holder));return;}
          el.scrollIntoView({block:'start'});scrollBy(0,-84);
        }
        function anchor(id){reveal(document.getElementById(id));}
        function heading(k){reveal(document.querySelectorAll('h1:not(.r-cont),h2:not(.r-cont),h3:not(.r-cont)')[k]);}
        // The nth match of text, counted over the page's text as one string, so a match may cross tags.
        function find(q,n){
          q=q.toLowerCase();
          var w=document.createTreeWalker(b,NodeFilter.SHOW_TEXT,{acceptNode:function(t){return t.parentNode.closest('script')?2:1;}}),nodes=[],text='',t;
          while((t=w.nextNode())){nodes.push(t);text+=t.data;}
          var low=text.toLowerCase(),hit=-1;
          for(var k=0;k<=n;k++){hit=low.indexOf(q,hit+1);if(hit<0)return;}
          function point(o){var s=0;for(var i=0;i<nodes.length;i++){if(o<=s+nodes[i].data.length)return[nodes[i],o-s];s+=nodes[i].data.length;}return[nodes[nodes.length-1],nodes[nodes.length-1].data.length];}
          var a=point(hit),e=point(hit+q.length),r=document.createRange();r.setStart(a[0],a[1]);r.setEnd(e[0],e[1]);
          try{CSS.highlights.set('hit',new Highlight(r));}catch(x){}
          // Scrolling, the match itself is brought a third of the way down; its block may be long.
          if(view==='scroll'){var rr=r.getBoundingClientRect();scrollTo(scrollX,rr.top+scrollY-vh/3);return;}
          reveal(a[0].parentNode);
        }
        function run(){
          if(flowing){
            if(view==='slides')pages=Array.prototype.slice.call(document.querySelectorAll('section.slide'));
            var track=function(){report();var m=de.scrollHeight-innerHeight;frac=m>0?scrollY/m:0;};
            track();addEventListener('scroll',track,{passive:true});
            ran=true;addEventListener('resize',relayout);return;
          }
          // Pictures are capped to a page before cutting, so one never overflows the page it is put on; the room left is the line's descent.
          Array.prototype.forEach.call(src.querySelectorAll('img'),function(im){im.style.maxHeight=(H-M[0]-M[2]-12)+'px';});
          // Cut in slices of a few ms: one long run holds the renderer, and the app's frames wait on it.
          var all=Array.prototype.slice.call((doc||src).childNodes);
          var g=(function*(){for(var i=0;i<all.length;i++){if(!c)newPage();yield* flow(all[i]);}})();
          out.style.visibility='hidden';
          (function step(){
            var end=performance.now()+12;
            while(performance.now()<end)if(g.next().done){out.style.visibility='';finish();return;}
            setTimeout(step,0);
          })();
        }
        function finish(){
          if(!c)newPage();
          src.parentNode.removeChild(src);
          if(whole){
            var all=pages.slice();out.innerHTML='';
            for(var i=0;i<all.length;i=firstOf(spreadOf(i)+1)){var sp=document.createElement('div');sp.className='spread';for(var j=i;j<Math.min(firstOf(spreadOf(i)+1),all.length);j++)sp.appendChild(all[j]);out.appendChild(sp);}
            spreads=out.children.length;
          }
          fit();report();
          addEventListener('scroll',report,{passive:true});
          ran=true;addEventListener('resize',relayout);
        }
        // A new width (the side panel, a turn of the device) keeps the place last read; measuring now would read the old layout.
        function relayout(){
          if(!ran)return;
          if(!flowing){fit();go(cur);}
          else if(view==='slides')go(cur);
          else scrollTo(scrollX,frac*Math.max(0,de.scrollHeight-innerHeight));
        }
        function setInset(p){inset=p;de.style.paddingLeft=p+'px';relayout();}
        // Sets the zoom to [s], keeping the middle of the screen in place; left out, only tells it.
        // Answers [zoom, whether a whole page's spread is now larger than the screen and pans].
        function zoom(s){
          if(s!=null&&!flowing){
            zs=String(s);
            if(ran){
              var sp=whole?out.children[spreadOf(cur)]:null;
              var m=sp?[(sp.scrollLeft+sp.clientWidth/2)/sp.scrollWidth,(sp.scrollTop+sp.clientHeight/2)/sp.scrollHeight]:[(scrollX+innerWidth/2)/de.scrollWidth,(scrollY+innerHeight/2)/de.scrollHeight];
              fit();
              if(sp){go(cur);sp.scrollLeft=m[0]*sp.scrollWidth-sp.clientWidth/2;sp.scrollTop=m[1]*sp.scrollHeight-sp.clientHeight/2;}
              else scrollTo(m[0]*de.scrollWidth-innerWidth/2,m[1]*de.scrollHeight-innerHeight/2);
              report();
            }
          }
          return flowing?null:[z,whole&&z>zp*1.01];
        }
        // Where the spread in view shows its pages, in CSS px of the screen, for the app's page curl. Older
        // WebViews give a zoomed box in unzoomed px; the spread, a screen wide, tells which.
        function box(){
          if(!whole||!ran)return[];
          var s=out.children[spreadOf(at())];if(!s)return[];
          var k=Math.abs(s.getBoundingClientRect().width-vw)<2?1:z;
          return Array.prototype.map.call(s.children,function(p){var r=p.getBoundingClientRect();return[r.left*k,r.top*k,r.right*k,r.bottom*k];});
        }
        window.R={go:go,turn:turn,heading:heading,find:find,anchor:anchor,inset:setInset,box:box,zoom:zoom};
        if(document.readyState==='complete')run();else addEventListener('load',run);
        })();
    """.trimIndent()

    /** [page] laid out for print: backgrounds kept, nothing clipped by scroll boxes, blocks not split across pages. */
    fun printPage(body: String, c: Colors, wide: Boolean = false): String = shell(body, c, wide, """
        @page{margin:14mm 13mm}
        *{-webkit-print-color-adjust:exact;print-color-adjust:exact}
        body{max-width:none;padding:0}
        pre{white-space:pre-wrap;overflow:visible}
        table{display:table;overflow:visible}
        table.csv th{position:static}
        thead{display:table-header-group}
        tr,img,pre,blockquote,.slide,.callout,.props{break-inside:avoid}
        h1,h2,h3,h4,h5,h6{break-after:avoid}
        section.chapter+section.chapter{break-before:page}
    """.trimIndent())

    private fun shell(
        body: String, c: Colors, wide: Boolean, extraCss: String, bodyAttrs: String = "", nonce: String? = null, minScale: Boolean = false,
        look: Look = Look(c.background),
    ): String {
        val css = """
            html{-webkit-text-size-adjust:100%}
            body{background:${c.background};color:${c.text};font-family:sans-serif;font-size:17px;line-height:1.6;margin:0 auto;padding:76px 18px 84px;${if (wide) "" else "max-width:820px;"}overflow-wrap:break-word;word-wrap:break-word}
            a{color:${c.accent}}
            h1,h2,h3,h4,h5,h6{line-height:1.25;margin:1.2em 0 .5em}
            h1{font-size:1.8em}h2{font-size:1.45em}h3{font-size:1.2em}
            p{margin:.6em 0}
            p.gap{margin:0;height:.6em}
            p.subtitle{font-size:1.15em;color:${c.muted}}
            img{max-width:100%;height:auto}
            hr{border:0;border-top:1px solid ${c.border}}
            code{background:${c.surface};border-radius:4px;padding:.1em .3em;font-size:.9em}
            pre{background:${c.surface};border-radius:6px;padding:10px 12px;overflow-x:auto;line-height:1.4}
            pre code{background:none;padding:0}
            blockquote{margin:.8em 0;padding:.2em 0 .2em 14px;border-left:3px solid ${c.border};color:${c.muted}}
            .callout{border-left-color:${c.accent};background:${c.surface};border-radius:0 6px 6px 0;padding:8px 12px;color:inherit}
            .callout-title{font-weight:600;margin:.2em 0;color:${c.accent}}
            mark{background:rgba(255,208,0,.4);color:inherit;border-radius:2px}
            table{border-collapse:collapse;display:block;overflow-x:auto;margin:.8em 0;max-width:100%}
            th,td{border:1px solid ${c.border};padding:5px 9px;vertical-align:top}
            th:not([align]){text-align:left}
            th{background:${c.surface}}
            td.num{text-align:right;font-variant-numeric:tabular-nums}
            table.csv{font-size:14px;line-height:1.35}
            table.csv th{position:sticky;top:0}
            table.sheet td{white-space:nowrap}
            .sheets{display:flex;flex-wrap:wrap;gap:6px}
            .sheets a{border:1px solid ${c.border};border-radius:999px;padding:2px 12px;text-decoration:none;font-size:14px}
            li:has(> input[type=checkbox]){list-style:none}
            li > input[type=checkbox]{margin:0 .4em 0 -1.3em;accent-color:${c.accent}}
            .props{border:1px solid ${c.border};border-radius:6px;padding:6px 10px;margin:0 0 1em;font-size:.88em;color:${c.muted}}
            .props b{color:${c.text};font-weight:600}
            .missing{color:${c.muted};font-style:italic}
            .slide{border:1px solid ${c.border};border-radius:10px;padding:10px 18px 14px;margin:0 0 18px}
            .slide-no{font-size:12px;color:${c.muted};margin-bottom:4px}
            .slide h2:first-of-type{margin-top:.3em}
            .deck-slide{position:relative;width:100%;container-type:inline-size;overflow:hidden;border-radius:4px;box-shadow:0 0 0 1px ${c.border};font-family:sans-serif;line-height:1.15}
            .deck-slide .shape{position:absolute;display:flex;flex-direction:column;overflow:hidden;box-sizing:border-box;padding:.6cqw 1cqw}
            .deck-slide .shape p{margin:0}
            .deck-slide .shape.pic{padding:0}
            .deck-slide .shape img{width:100%;height:100%;object-fit:fill;max-width:none}
            .deck-slide .shape table{display:table;font-size:inherit;margin:0;width:100%}
            .deck-slide .shape th,.deck-slide .shape td{border-color:rgba(0,0,0,.25);padding:.3cqw .6cqw}
            .notes{border-top:1px dashed ${c.border};margin-top:12px;padding-top:6px;font-size:.88em;color:${c.muted}}
            .note{font-size:13px;color:${c.muted};margin:.6em 0}
            .math{display:inline-block;background:currentColor;-webkit-mask-size:100% 100%;-webkit-mask-repeat:no-repeat}
            .math-block{text-align:center;margin:.8em 0;overflow-x:auto}
            pre.text{white-space:pre-wrap;background:none;padding:0;font-family:inherit;font-size:1em;line-height:1.6}
            pre.code{white-space:pre-wrap;word-break:break-word;font-size:14px}
            .x-t{color:${c.accent}}
            .x-a{color:${c.text};opacity:.8}
            .x-v{color:${c.muted}}
            .x-c{color:${c.muted};font-style:italic}
            .poem{margin:.8em 0 .8em 1.5em}
            html{background:${look.around}}
            body{min-height:100vh;box-sizing:border-box}
            body:has(> article.doc),body:has(section.slide){background:transparent}
            ${if (look.docFilter.isEmpty()) "" else "article.doc:not(.content),.page:has(> .doc){filter:${look.docFilter}}"}
            ${if (look.imageFilter.isEmpty()) "" else ".doc img{filter:${look.imageFilter}}"}
            ${if (!look.docPaper) "" else ".doc,.page:has(> .doc){background:${c.background}!important}.doc{color:${c.text}!important}.doc [style*=\"color:#000000\"]{color:inherit!important}.doc a{color:${c.accent}!important}.doc th,.doc td{border-color:${c.border}!important}"}
            ${if (look.paperLook.isEmpty()) "" else "body.scroll:not(:has(> article.doc)),.page:not(:has(> .doc)){background-image:${look.paperLook}}"}
            ::highlight(hit){background:rgba(255,200,0,.55);color:inherit}
            .doc{display:block;background:#fff;color:#000;font-size:11pt;line-height:1.15;margin:0 auto;box-sizing:border-box;max-width:100%;box-shadow:0 1px 5px rgba(0,0,0,.4)}
            .doc a{color:#1155cc}
            .doc p,.doc h1,.doc h2,.doc h3,.doc h4,.doc h5,.doc h6{margin:0}
            .doc table{display:table}
            .doc ul,.doc ol{margin:0;padding-left:1.6em}
            .doc li > p{margin-left:0!important;text-indent:0!important}
            .doc th,.doc td{border-color:#999}
        """.trimIndent()
        // Only the reader's own script may run; anything a file brings stays inert.
        val policy = "default-src 'none'; img-src data: $BOOK_IMAGES; style-src 'unsafe-inline'; script-src " + (nonce?.let { "'nonce-$it'" } ?: "'none'")
        return "<!DOCTYPE html><html><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width, initial-scale=1${if (minScale) ", minimum-scale=1" else ""}\">" +
            "<meta http-equiv=\"Content-Security-Policy\" content=\"$policy\">" +
            "<style>$css\n$extraCss</style></head><body$bodyAttrs>$body</body></html>"
    }

    // --- Markdown ---

    private val mdExtensions = listOf(
        TablesExtension.create(), StrikethroughExtension.create(), TaskListItemsExtension.create(), AutolinkExtension.create(),
    )
    private val mdParser: Parser by lazy { Parser.builder().extensions(mdExtensions).build() }
    private val mdRenderer: HtmlRenderer by lazy { HtmlRenderer.builder().extensions(mdExtensions).build() }

    /** Typesets a LaTeX formula to HTML for [markdown], or null to keep its source as written. */
    fun interface MathTypeset { fun html(latex: String, display: Boolean): String? }

    /** [source] is the Markdown file; [image] reads a local image it links to (path as written), or null. */
    fun markdown(source: String, labels: Labels = Labels(), math: MathTypeset? = null, image: ZipRead? = null): String {
        val text = source.removePrefix("\uFEFF").replace("\r\n", "\n")
        if (text.isBlank()) return "<p class=\"missing\">${esc(labels.empty)}</p>"
        val (front, body) = splitFrontmatter(text)
        var html = mdRenderer.render(mdParser.parse(obsidianSyntax(body, math)))
        html = callouts(html)
        html = localImages(html, labels, image)
        return frontmatterHtml(front) + html
    }

    /** Splits a leading YAML block (between --- lines) from the Markdown body. */
    internal fun splitFrontmatter(text: String): Pair<String?, String> {
        if (!text.startsWith("---\n")) return null to text
        val end = Regex("^(---|\\.\\.\\.)\\s*$", RegexOption.MULTILINE).find(text, 4) ?: return null to text
        return text.substring(4, end.range.first).trimEnd('\n') to text.substring(end.range.last + 1).trimStart('\n')
    }

    private fun frontmatterHtml(front: String?): String {
        if (front.isNullOrBlank()) return ""
        val rows = ArrayList<Pair<String, MutableList<String>>>()
        for (line in front.lines()) {
            val item = Regex("^\\s+-\\s*(.*)$").find(line)
            val pair = Regex("^([^\\s:#][^:]*):\\s*(.*)$").find(line)
            when {
                item != null && rows.isNotEmpty() -> rows.last().second.add(item.groupValues[1].trim().trim('"', '\''))
                pair != null -> rows.add(pair.groupValues[1].trim() to mutableListOf<String>().apply {
                    pair.groupValues[2].trim().trim('"', '\'').takeIf { it.isNotEmpty() }?.let { add(it) }
                })
            }
        }
        if (rows.isEmpty()) return ""
        return rows.joinToString("", "<div class=\"props\">", "</div>") { (k, v) ->
            "<div><b>${esc(k)}</b>: ${esc(v.joinToString(", "))}</div>"
        }
    }

    private val wikiEmbed = Regex("!\\[\\[([^\\]\\n]+)]]")
    private val wikiLink = Regex("\\[\\[([^\\]\\n]+)]]")
    private val highlight = Regex("==([^=\\n](?:[^\\n]*?[^=\\n])?)==")

    /** Rewrites Obsidian syntax ([[links]], ![[embeds]], ==marks==) to CommonMark. $maths$ goes
     * through [math]; code is left alone. */
    internal fun obsidianSyntax(body: String, math: MathTypeset? = null): String {
        val out = StringBuilder(body.length + 64)
        var fence: String? = null
        var mathBlock: MutableList<String>? = null
        for (line in body.split('\n')) {
            val trimmed = line.trimStart()
            val marker = Regex("^(`{3,}|~{3,})").find(trimmed)?.value
            val mathFence = math != null && MATH_FENCE.matches(line)
            when {
                mathBlock != null -> {
                    if (!mathFence) { mathBlock.add(line.trim()); continue }
                    val latex = mathBlock.joinToString(" ").trim()
                    out.append("\n").append(math!!.html(latex, true) ?: "$$\n$latex\n$$").append("\n")
                    mathBlock = null
                }
                fence != null -> { if (marker != null && marker[0] == fence[0] && marker.length >= fence.length) fence = null; out.append(line) }
                marker != null -> { fence = marker; out.append(line) }
                mathFence -> { mathBlock = ArrayList(); continue }
                line.startsWith("    ") || line.startsWith("\t") -> out.append(line)
                else -> out.append(rewriteInline(line, math))
            }
            out.append('\n')
        }
        mathBlock?.let { out.append("$$\n").append(it.joinToString("\n")).append('\n') }
        return out.toString().removeSuffix("\n")
    }

    /** Applies the wikilink/highlight/maths rewrite outside `code spans` only. */
    private fun rewriteInline(line: String, math: MathTypeset?): String {
        if (!line.contains("[[") && !line.contains("==") && (math == null || !line.contains('$'))) return line
        val parts = line.split('`')
        // An odd part is code only when a closing backtick follows it.
        return parts.mapIndexed { i, part ->
            if (i % 2 == 1 && i < parts.lastIndex) part else {
                var p = wikiEmbed.replace(part) { m ->
                    val target = m.groupValues[1].substringBefore('|').trim()
                    if (mimeOf(target) != null) "![](<$target>)" else wikiMarkdown(m.groupValues[1])
                }
                p = wikiLink.replace(p) { wikiMarkdown(it.groupValues[1]) }
                p = highlight.replace(p) { "<mark>${it.groupValues[1]}</mark>" }
                if (math != null) mathSpans(p, math) else p
            }
        }.joinToString("`")
    }

    /** Replaces each $inline$ or $$display$$ span in [text] with its typeset HTML, by the note import's rules. */
    private fun mathSpans(text: String, math: MathTypeset): String {
        if ('$' !in text) return text
        val out = StringBuilder()
        var i = 0
        while (i < text.length) {
            val span = if (text[i] == '$' && (i == 0 || text[i - 1] != '\\')) mathSpan(text, i) else null
            if (span == null) { out.append(text[i]); i++; continue }
            val n = if (span.second) 2 else 1
            val html = math.html(text.substring(i + n, span.first).trim(), span.second)
            out.append(html ?: text.substring(i, span.first + n))
            i = span.first + n
        }
        return out.toString()
    }

    /** A typeset formula as an alpha [png] tinted with the text colour, so it follows the theme; sizes in CSS px. */
    fun mathHtml(latex: String, png: ByteArray, width: Double, ascent: Double, descent: Double, display: Boolean): String {
        fun px(v: Double) = String.format(java.util.Locale.ROOT, "%.2fpx", v)
        val url = "data:image/png;base64," + Base64.getEncoder().encodeToString(png)
        val span = "<span class=\"math\" role=\"img\" aria-label=\"${esc(latex)}\" style=\"width:${px(width)};height:${px(ascent + descent)};" +
            "vertical-align:-${px(descent)};-webkit-mask-image:url($url)\"></span>"
        return if (display) "<div class=\"math-block\">$span</div>" else span
    }

    private fun wikiMarkdown(inner: String): String {
        val target = inner.substringBefore('|').trim()
        val alias = inner.substringAfter('|', "").trim()
        val file = target.substringBefore('#').trim()
        val shown = alias.ifEmpty { if (file.isEmpty()) target.removePrefix("#") else target.replace("#", " > ") }
        val label = shown.replace("\\", "\\\\").replace("[", "\\[").replace("]", "\\]")
        if (file.isEmpty()) return label
        return "[$label](<$WIKI_SCHEME:${percent(file)}>)"
    }

    private fun percent(s: String): String = java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    private val calloutStart = Regex("<blockquote>\\s*<p>\\[!([A-Za-z0-9_-]+)][+-]?[ \\t]*([^\\n<]*)(\\n|</p>)")

    /** Obsidian callouts (> [!note] Title) as styled boxes instead of a literal "[!note]". */
    internal fun callouts(html: String): String = calloutStart.replace(html) { m ->
        val type = m.groupValues[1].lowercase()
        val title = m.groupValues[2].trim().ifEmpty { type.replaceFirstChar { it.uppercase() } }
        val rest = if (m.groupValues[3] == "</p>") "" else "<p>"
        "<blockquote class=\"callout callout-$type\"><p class=\"callout-title\">$title</p>$rest"
    }

    internal val imgTag = Regex("<img\\b[^>]*>", RegexOption.IGNORE_CASE)
    private val attr = { name: String -> Regex("\\s$name=\"([^\"]*)\"") }

    /** Local images are embedded through [read]; the rest (not synced, or remote with the network off) become their alt text. */
    private fun localImages(html: String, labels: Labels, read: ZipRead?): String {
        val images = read?.let { Images(labels, it) }
        return imgTag.replace(html) { m ->
            val src = attr("src").find(m.value)?.groupValues?.get(1).orEmpty()
            val local = images != null && !src.contains("://") && mimeOf(src) != null
            // Unescaped here because Images escapes it again.
            val alt = attr("alt").find(m.value)?.groupValues?.get(1).orEmpty()
                .replace("&quot;", "\"").replace("&lt;", "<").replace("&gt;", ">").replace("&#39;", "'").replace("&amp;", "&")
            when {
                src.startsWith("data:") -> m.value
                local -> images!!.tag(java.net.URLDecoder.decode(src.replace("&amp;", "&").replace("+", "%2B"), "UTF-8"), alt)
                else -> "<span class=\"missing\">[${esc(alt.ifEmpty { labels.image })}]</span>"
            }
        }
    }

    // --- Images ---

    /** A picture file shown on its own, at any size (the embed budget is for images inside documents). */
    fun image(bytes: ByteArray, name: String): String =
        "<img src=\"data:${mimeOf(name)};base64,${Base64.getEncoder().encodeToString(bytes)}\" alt=\"${esc(name)}\">"

    // --- CSV ---

    fun csv(source: String, labels: Labels = Labels()): String {
        val text = source.removePrefix("\uFEFF")
        if (text.isBlank()) return "<p class=\"missing\">${esc(labels.empty)}</p>"
        val rows = parseCsv(text, detectDelimiter(text), MAX_CSV_ROWS + 1)
        val truncated = rows.size > MAX_CSV_ROWS
        val shown = if (truncated) rows.subList(0, MAX_CSV_ROWS) else rows
        val width = shown.maxOf { it.size }
        val sb = StringBuilder("<table class=\"csv\"><thead><tr>")
        for (c in 0 until width) sb.append("<th>").append(esc(shown[0].getOrElse(c) { "" })).append("</th>")
        sb.append("</tr></thead><tbody>")
        for (r in 1 until shown.size) {
            sb.append("<tr>")
            for (c in 0 until width) {
                val v = shown[r].getOrElse(c) { "" }
                sb.append(if (numeric.matches(v.trim())) "<td class=\"num\">" else "<td>").append(esc(v)).append("</td>")
            }
            sb.append("</tr>")
        }
        sb.append("</tbody></table>")
        if (truncated) sb.append("<p class=\"note\">").append(esc(labels.truncatedRows(MAX_CSV_ROWS))).append("</p>")
        return sb.toString()
    }

    internal val numeric = Regex("^[-+]?[\\d\\s.,]*\\d[%]?$")

    /** The delimiter that splits the first line most often, outside quotes. */
    internal fun detectDelimiter(text: String): Char {
        val first = text.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty()
        return listOf(',', ';', '\t', '|').maxBy { d ->
            var n = 0
            var quoted = false
            for (ch in first) { if (ch == '"') quoted = !quoted else if (ch == d && !quoted) n++ }
            n
        }
    }

    /** RFC 4180 rows (quoted fields, doubled quotes, newlines in quotes), at most [limit] of them. */
    internal fun parseCsv(text: String, delimiter: Char, limit: Int = Int.MAX_VALUE): List<List<String>> {
        val rows = ArrayList<List<String>>()
        var row = ArrayList<String>()
        val field = StringBuilder()
        var quoted = false
        var i = 0
        fun endRow() {
            row.add(field.toString()); field.setLength(0)
            if (!(row.size == 1 && row[0].isEmpty())) rows.add(row)
            row = ArrayList()
        }
        while (i < text.length && rows.size < limit) {
            val ch = text[i]
            if (quoted) {
                if (ch == '"') {
                    if (i + 1 < text.length && text[i + 1] == '"') { field.append('"'); i++ } else quoted = false
                } else field.append(ch)
            } else when (ch) {
                '"' -> if (field.isEmpty()) quoted = true else field.append(ch)
                delimiter -> { row.add(field.toString()); field.setLength(0) }
                '\r' -> Unit
                '\n' -> endRow()
                else -> field.append(ch)
            }
            i++
        }
        if (rows.size < limit && (field.isNotEmpty() || row.isNotEmpty())) endRow()
        return rows
    }

    // --- shared XML helpers ---

    internal fun local(name: String?): String = name?.substringAfterLast(':') ?: ""

    internal fun XmlPullParser.attr(localName: String): String? {
        for (i in 0 until attributeCount) if (local(getAttributeName(i)) == localName) return getAttributeValue(i)
        return null
    }

    /** The relationship id (r:id), which can sit beside an unprefixed id attribute. */
    internal fun XmlPullParser.relId(): String? {
        for (i in 0 until attributeCount) getAttributeName(i).let { if (it.contains(':') && local(it) == "id") return getAttributeValue(i) }
        return null
    }

    /** Streams [bytes] through a fresh parser, calling [onStart]/[onText]/[onEnd] with local tag names. */
    internal inline fun walk(
        newParser: () -> XmlPullParser, bytes: ByteArray,
        onStart: (XmlPullParser, String) -> Unit, onText: (String) -> Unit = {}, onEnd: (String) -> Unit = {},
    ) {
        val p = newParser()
        p.setInput(bytes.inputStream(), "UTF-8")
        var e = p.eventType
        while (e != XmlPullParser.END_DOCUMENT) {
            when (e) {
                XmlPullParser.START_TAG -> onStart(p, local(p.name))
                XmlPullParser.TEXT -> onText(p.text)
                XmlPullParser.END_TAG -> onEnd(local(p.name))
            }
            e = p.next()
        }
    }

    internal class Rel(val target: String, val type: String, val external: Boolean)

    /** A part's relationships (id -> resolved target), from its _rels file. [baseDir] is the part's folder. */
    internal fun rels(newParser: () -> XmlPullParser, bytes: ByteArray?, baseDir: String): Map<String, Rel> {
        if (bytes == null) return emptyMap()
        val out = HashMap<String, Rel>()
        walk(newParser, bytes, onStart = { p, name ->
            if (name == "Relationship") {
                val id = p.attr("Id") ?: return@walk
                val target = p.attr("Target") ?: return@walk
                val external = p.attr("TargetMode") == "External"
                out[id] = Rel(if (external) target else resolvePath(baseDir, target), p.attr("Type").orEmpty(), external)
            }
        })
        return out
    }

    internal fun resolvePath(baseDir: String, target: String): String {
        if (target.startsWith("/")) return target.removePrefix("/")
        val parts = ArrayList(baseDir.split('/').filter { it.isNotEmpty() })
        for (seg in target.split('/')) when (seg) {
            "", "." -> Unit
            ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.lastIndex)
            else -> parts.add(seg)
        }
        return parts.joinToString("/")
    }

    /** Embeds images as data URIs within an overall budget; the type is read from the bytes. */
    internal class Images(private val labels: Labels, private val zip: ZipRead? = null) {
        private var spent = 0L

        fun tag(path: String, alt: String = ""): String = zip?.read(path)?.let { tag(it, alt) } ?: missing(alt)

        fun tag(bytes: ByteArray, alt: String = ""): String {
            val mime = sniff(bytes) ?: return missing(alt)
            if (bytes.size > MAX_IMAGE_BYTES || spent + bytes.size > MAX_IMAGE_TOTAL) return missing(alt)
            spent += bytes.size
            return "<img src=\"data:$mime;base64,${Base64.getEncoder().encodeToString(bytes)}\" alt=\"${esc(alt)}\">"
        }

        private fun missing(alt: String) = "<span class=\"missing\">[${esc(alt.ifEmpty { labels.image })}]</span>"

        private fun sniff(b: ByteArray): String? = when {
            b.size > 3 && b[0] == 0xFF.toByte() && b[1] == 0xD8.toByte() -> "image/jpeg"
            b.size > 8 && b[0] == 0x89.toByte() && b[1] == 'P'.code.toByte() && b[2] == 'N'.code.toByte() -> "image/png"
            b.size > 6 && String(b, 0, 3, Charsets.ISO_8859_1) == "GIF" -> "image/gif"
            b.size > 12 && String(b, 0, 4, Charsets.ISO_8859_1) == "RIFF" && String(b, 8, 4, Charsets.ISO_8859_1) == "WEBP" -> "image/webp"
            b.size > 2 && b[0] == 'B'.code.toByte() && b[1] == 'M'.code.toByte() -> "image/bmp"
            b.size > 5 && String(b, 0, minOf(b.size, 256), Charsets.ISO_8859_1).let { it.contains("<svg") } -> "image/svg+xml"
            else -> null
        }
    }

    private fun mimeOf(path: String): String? = when (path.substringBefore('?').substringAfterLast('.').lowercase()) {
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "gif" -> "image/gif"
        "bmp" -> "image/bmp"
        "webp" -> "image/webp"
        "svg" -> "image/svg+xml"
        else -> null
    }

    internal fun isOff(v: String?) = v == "0" || v == "false" || v == "off" || v == "none"

    internal fun styled(text: String, bold: Boolean, italic: Boolean, underline: Boolean, strike: Boolean, vert: String?): String {
        if (text.isEmpty()) return ""
        var s = esc(text)
        if (bold) s = "<b>$s</b>"
        if (italic) s = "<i>$s</i>"
        if (underline) s = "<u>$s</u>"
        if (strike) s = "<s>$s</s>"
        if (vert == "superscript") s = "<sup>$s</sup>" else if (vert == "subscript") s = "<sub>$s</sub>"
        return s
    }

    // --- DOCX ---

    fun docx(zip: ZipRead, newParser: () -> XmlPullParser, labels: Labels = Labels()): String {
        val document = zip.read("word/document.xml") ?: throw IllegalArgumentException("not a Word document")
        val rels = rels(newParser, zip.read("word/_rels/document.xml.rels"), "word")
        val headings = docxHeadings(newParser, zip.read("word/styles.xml"))
        val (defaults, styleCss) = docxStyles(newParser, zip.read("word/styles.xml"))
        var pageSize = 21.0 to 29.7
        var margins = listOf(2.54, 2.54, 2.54, 2.54)
        val ordered = docxNumbering(newParser, zip.read("word/numbering.xml"))
        val images = Images(labels, zip)

        val out = StringBuilder()
        val lists = ArrayList<Boolean>() // open list levels, true = ordered
        fun closeLists() { while (lists.isNotEmpty()) out.append(if (lists.removeAt(lists.lastIndex)) "</ol>" else "</ul>") }

        class Para { val html = StringBuilder(); var style: String? = null; var numId: String? = null; var ilvl = 0; var align: String? = null; val css = LinkedHashMap<String, String>() }
        // A stack, because a text box inside a paragraph holds paragraphs of its own.
        val paras = ArrayList<Para>()
        var inPPr = false
        var inRPr = false
        var inText = false
        var skipDepth = 0 // inside mc:Fallback, which repeats mc:Choice
        var bold = false; var italic = false; var underline = false; var strike = false; var vert: String? = null
        val runCss = LinkedHashMap<String, String>()
        val linkOpen = ArrayList<Boolean>()

        walk(newParser, document, onStart = { p, name ->
            if (skipDepth > 0) { skipDepth++; return@walk }
            when (name) {
                "Fallback" -> skipDepth = 1
                "tbl" -> { closeLists(); out.append("<table>") }
                "tr" -> out.append("<tr>")
                "tc" -> out.append("<td>")
                "p" -> paras.add(Para())
                "pPr" -> inPPr = true
                "pStyle" -> if (inPPr) paras.lastOrNull()?.style = p.attr("val")
                "numId" -> if (inPPr) paras.lastOrNull()?.numId = p.attr("val")
                "ilvl" -> if (inPPr) paras.lastOrNull()?.ilvl = p.attr("val")?.toIntOrNull() ?: 0
                "jc" -> if (inPPr) paras.lastOrNull()?.align = p.attr("val")
                "spacing", "ind" -> if (inPPr) paras.lastOrNull()?.let { docxCss(p, name, it.css) }
                "sz", "color", "rFonts", "highlight", "shd" -> if (inRPr) docxCss(p, name, runCss)
                "pgSz" -> { val w = twipsCm(p.attr("w")); val h = twipsCm(p.attr("h")); if (w != null && h != null && w > 0 && h > 0) pageSize = w to h }
                "pgMar" -> margins = listOf("top", "right", "bottom", "left").mapIndexed { i, k -> twipsCm(p.attr(k))?.coerceAtLeast(0.0) ?: margins[i] }
                "r" -> { bold = false; italic = false; underline = false; strike = false; vert = null; runCss.clear() }
                "rPr" -> inRPr = !inPPr
                "b" -> if (inRPr) bold = !isOff(p.attr("val"))
                "i" -> if (inRPr) italic = !isOff(p.attr("val"))
                "u" -> if (inRPr) underline = !isOff(p.attr("val"))
                "strike", "dstrike" -> if (inRPr) strike = !isOff(p.attr("val"))
                "vertAlign" -> if (inRPr) vert = p.attr("val")
                "t" -> inText = true
                "tab" -> if (!inPPr) paras.lastOrNull()?.html?.append("&emsp;")
                "br", "cr" -> paras.lastOrNull()?.html?.append("<br>")
                "hyperlink" -> {
                    val href = p.relId()?.let { rels[it] }?.takeIf { it.external }?.target
                        ?: p.attr("anchor")?.let { "#$it" }
                    if (href != null) paras.lastOrNull()?.html?.append("<a href=\"${esc(href)}\">")
                    linkOpen.add(href != null)
                }
                "blip" -> p.attr("embed")?.let { rels[it] }?.let { paras.lastOrNull()?.html?.append(images.tag(it.target)) }
                "imagedata" -> p.relId()?.let { rels[it] }?.let { paras.lastOrNull()?.html?.append(images.tag(it.target)) }
            }
        }, onText = {
            if (inText && skipDepth == 0) paras.lastOrNull()?.html?.let { h ->
                val text = styled(it, bold, italic, underline, strike, vert)
                if (runCss.isEmpty() || text.isEmpty()) h.append(text) else h.append("<span style=\"").append(cssOf(runCss)).append("\">").append(text).append("</span>")
            }
        }, onEnd = { name ->
            if (skipDepth > 0) { skipDepth--; return@walk }
            when (name) {
                "t" -> inText = false
                "pPr" -> inPPr = false
                "rPr" -> inRPr = false
                "hyperlink" -> if (linkOpen.removeLastOrNull() == true) paras.lastOrNull()?.html?.append("</a>")
                "tc" -> { closeLists(); out.append("</td>") }
                "tr" -> out.append("</tr>")
                "tbl" -> out.append("</table>")
                "p" -> {
                    val para = paras.removeLastOrNull() ?: return@walk
                    val content = para.html.toString()
                    val align = para.align
                    val ilvl = para.ilvl
                    val level = para.style?.let { headings[it] ?: headingFromId(it) }
                    val listId = para.numId?.takeIf { it != "0" }
                    // The paragraph's style, then its own settings over it.
                    val look = LinkedHashMap<String, String>().apply {
                        // Spacing is not inherited, so the base paragraph spacing goes on each paragraph.
                        defaults.filterKeys { it.startsWith("margin") || it == "text-indent" }.let(::putAll)
                        para.style?.let { styleCss[it] }?.let(::putAll)
                        putAll(para.css)
                    }
                    val styleAttr = if (look.isEmpty()) "" else " style=\"${cssOf(look)}\""
                    when {
                        level != null && level > 0 -> { closeLists(); out.append("<h$level$styleAttr>$content</h$level>") }
                        level == 0 -> { closeLists(); out.append("<p class=\"subtitle\">$content</p>") }
                        listId != null -> {
                            val isOrdered = ordered[listId]?.get(ilvl) ?: false
                            val depth = ilvl.coerceIn(0, 8) + 1
                            while (lists.size > depth) out.append(if (lists.removeAt(lists.lastIndex)) "</ol>" else "</ul>")
                            if (lists.size == depth && lists.last() != isOrdered) out.append(if (lists.removeAt(lists.lastIndex)) "</ol>" else "</ul>")
                            while (lists.size < depth) { lists.add(isOrdered); out.append(if (isOrdered) "<ol>" else "<ul>") }
                            out.append("<li>$content</li>")
                        }
                        content.isBlank() -> { closeLists(); out.append("<p class=\"gap\"></p>") }
                        else -> {
                            closeLists()
                            when (align) { "center" -> "center"; "right", "end" -> "right"; "both", "distribute" -> "justify"; "left", "start" -> "left"; else -> null }?.let { look["text-align"] = it }
                            out.append(if (look.isEmpty()) "<p>" else "<p style=\"${cssOf(look)}\">").append(content).append("</p>")
                        }
                    }
                }
            }
        })
        closeLists()
        if (out.isBlank()) return "<p class=\"missing\">${esc(labels.empty)}</p>"
        return docPage(pageSize, margins, cssOf(defaults.filterKeys { !it.startsWith("margin") && it != "text-indent" }), out.toString())
    }

    /** Twentieths of a point, as Word measures, in centimetres. */
    private fun twipsCm(v: String?): Double? = v?.toDoubleOrNull()?.let { it / 1440 * 2.54 }

    private fun twipsPt(v: String?): String? = v?.toDoubleOrNull()?.let { String.format(java.util.Locale.ROOT, "%.1fpt", it / 20) }

    internal fun cssOf(css: Map<String, String>) = esc(css.entries.joinToString("") { "${it.key}:${it.value};" })

    /** Lays out a document on pages of [size] cm with [margins] and the base [css]. Pages keep their own
     * colours, like paper, whatever the reader theme. */
    internal fun docPage(size: Pair<Double, Double>, margins: List<Double>, css: String, body: String): String {
        fun cm(v: Double) = String.format(java.util.Locale.ROOT, "%.3f", v)
        val page = (listOf(size.first, size.second) + margins).joinToString(" ") { cm(it) }
        // Scrolling, it is one long sheet as wide as its page, its margins narrower on a small screen.
        val sheet = "width:${cm(size.first)}cm;padding:" + margins.joinToString(" ") { "min(${cm(it)}cm,6vw)" } + ";"
        return "<article class=\"doc\" data-page=\"$page\" style=\"$sheet$css\">$body</article>"
    }

    /** One Word paragraph or run setting as CSS, into [css]. */
    private fun docxCss(p: XmlPullParser, name: String, css: MutableMap<String, String>) {
        when (name) {
            "jc" -> when (p.attr("val")) { "center" -> "center"; "right", "end" -> "right"; "both", "distribute" -> "justify"; "left", "start" -> "left"; else -> null }?.let { css["text-align"] = it }
            "spacing" -> {
                twipsPt(p.attr("before"))?.let { css["margin-top"] = it }
                twipsPt(p.attr("after"))?.let { css["margin-bottom"] = it }
                p.attr("line")?.toDoubleOrNull()?.let { line ->
                    css["line-height"] = if ((p.attr("lineRule") ?: "auto") == "auto") String.format(java.util.Locale.ROOT, "%.2f", line / 240) else twipsPt(line.toString())!!
                }
            }
            "ind" -> {
                (twipsPt(p.attr("left")) ?: twipsPt(p.attr("start")))?.let { css["margin-left"] = it }
                (twipsPt(p.attr("right")) ?: twipsPt(p.attr("end")))?.let { css["margin-right"] = it }
                twipsPt(p.attr("firstLine"))?.let { css["text-indent"] = it }
                twipsPt(p.attr("hanging"))?.let { css["text-indent"] = "-$it" }
            }
            "sz" -> p.attr("val")?.toDoubleOrNull()?.let { css["font-size"] = String.format(java.util.Locale.ROOT, "%.1fpt", it / 2) }
            "color" -> p.attr("val")?.takeIf { it.length == 6 && it != "auto" }?.let { css["color"] = "#$it" }
            "rFonts" -> p.attr("ascii")?.let { css["font-family"] = "'${it.replace("'", "")}',sans-serif" }
            "highlight" -> p.attr("val")?.takeIf { it != "none" }?.let { css["background"] = it.lowercase() }
            "shd" -> p.attr("fill")?.takeIf { it.length == 6 && it != "auto" }?.let { css["background"] = "#$it" }
            "b" -> css["font-weight"] = if (isOff(p.attr("val"))) "normal" else "bold"
            "i" -> css["font-style"] = if (isOff(p.attr("val"))) "normal" else "italic"
        }
    }

    /** The document's default look, and each style's own look over the styles it is based on. */
    private fun docxStyles(newParser: () -> XmlPullParser, bytes: ByteArray?): Pair<Map<String, String>, Map<String, Map<String, String>>> {
        val defaults = LinkedHashMap<String, String>()
        if (bytes == null) return defaults to emptyMap()
        val own = HashMap<String, LinkedHashMap<String, String>>()
        val basedOn = HashMap<String, String>()
        var id: String? = null
        var normal: String? = null
        var inDefaults = false
        walk(newParser, bytes, onStart = { p, name ->
            when (name) {
                "docDefaults" -> inDefaults = true
                "style" -> {
                    id = p.attr("styleId")?.takeIf { p.attr("type") == "paragraph" }
                    if (id != null && (p.attr("default") == "1" || p.attr("default") == "true")) normal = id
                }
                "basedOn" -> id?.let { s -> p.attr("val")?.let { basedOn[s] = it } }
                "jc", "spacing", "ind", "sz", "color", "rFonts", "b", "i" -> when {
                    inDefaults -> docxCss(p, name, defaults)
                    id != null -> docxCss(p, name, own.getOrPut(id!!) { LinkedHashMap() })
                }
            }
        }, onEnd = { name ->
            if (name == "docDefaults") inDefaults = false
            if (name == "style") id = null
        })
        fun resolve(s: String, depth: Int = 0): Map<String, String> {
            val parent = basedOn[s]?.takeIf { depth < 10 }?.let { resolve(it, depth + 1) }.orEmpty()
            return LinkedHashMap(parent).apply { own[s]?.let(::putAll) }
        }
        // Paragraphs without a style take the default one, so it is the document's base look.
        normal?.let { defaults.putAll(resolve(it)) }
        return defaults to own.keys.associateWith { resolve(it) }
    }

    private fun headingFromId(id: String): Int? {
        val lower = id.lowercase()
        if (lower == "title") return 1
        if (lower == "subtitle") return 0
        return Regex("^heading\\s*(\\d)$").find(lower)?.groupValues?.get(1)?.toInt()?.coerceIn(1, 6)
    }

    /** Style id -> heading level (0 = subtitle), from each style's name or outline level. */
    private fun docxHeadings(newParser: () -> XmlPullParser, bytes: ByteArray?): Map<String, Int> {
        if (bytes == null) return emptyMap()
        val out = HashMap<String, Int>()
        var id: String? = null
        walk(newParser, bytes, onStart = { p, name ->
            when (name) {
                "style" -> id = p.attr("styleId")
                "name" -> id?.let { sid -> headingFromId(p.attr("val").orEmpty())?.let { out[sid] = it } }
                "outlineLvl" -> id?.let { sid -> p.attr("val")?.toIntOrNull()?.takeIf { it in 0..5 }?.let { if (sid !in out) out[sid] = it + 1 } }
            }
        }, onEnd = { if (it == "style") id = null })
        return out
    }

    /** numId -> (level -> ordered), resolving each num through its abstract definition. */
    private fun docxNumbering(newParser: () -> XmlPullParser, bytes: ByteArray?): Map<String, Map<Int, Boolean>> {
        if (bytes == null) return emptyMap()
        val abstract = HashMap<String, HashMap<Int, Boolean>>()
        val numToAbstract = HashMap<String, String>()
        var absId: String? = null
        var lvl = -1
        var numId: String? = null
        walk(newParser, bytes, onStart = { p, name ->
            when (name) {
                "abstractNum" -> absId = p.attr("abstractNumId")
                "lvl" -> lvl = p.attr("ilvl")?.toIntOrNull() ?: -1
                "numFmt" -> {
                    val a = absId
                    if (a != null && lvl >= 0) abstract.getOrPut(a) { HashMap() }[lvl] = p.attr("val").let { it != "bullet" && it != "none" }
                }
                "num" -> numId = p.attr("numId")
                "abstractNumId" -> numId?.let { n -> p.attr("val")?.let { numToAbstract[n] = it } }
            }
        }, onEnd = { name ->
            when (name) {
                "abstractNum" -> absId = null
                "lvl" -> lvl = -1
                "num" -> numId = null
            }
        })
        return numToAbstract.mapValues { (_, a) -> abstract[a].orEmpty() }
    }

    // --- text utils ---

    fun esc(s: String): String {
        val sb = StringBuilder(s.length + 16)
        for (ch in s) when (ch) {
            '&' -> sb.append("&amp;")
            '<' -> sb.append("&lt;")
            '>' -> sb.append("&gt;")
            '"' -> sb.append("&quot;")
            else -> sb.append(ch)
        }
        return sb.toString()
    }
}
