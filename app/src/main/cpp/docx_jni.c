#include <jni.h>
#include <stdbool.h>

extern bool xnotes_convert(int input, int output);

JNIEXPORT jboolean JNICALL
Java_com_xnotes_platform_DocxService_convert(JNIEnv *env, jobject self, jint input, jint output) {
    return xnotes_convert(input, output);
}
