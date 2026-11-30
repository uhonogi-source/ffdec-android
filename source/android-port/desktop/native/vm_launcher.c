/* Flash Pocket: Android ART -> embedded HotSpot invocation bridge. */
#include <jni.h>
#include <dlfcn.h>
#include <stdlib.h>
#include <string.h>
#include <pthread.h>
#include <stdatomic.h>

static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER;
static int started;
static _Atomic(JavaVM *) hotspot_vm;
static jclass bootstrap_global;
static jmethodID open_file_method;

static void fail(JNIEnv *env, const char *message) {
    jclass c = (*env)->FindClass(env, "java/lang/IllegalStateException");
    if (c) (*env)->ThrowNew(env, c, message);
}

JNIEXPORT jint JNICALL Java_dev_flashpocket_desktop_DesktopVM_launch(
    JNIEnv *env, jclass cls, jstring path, jobjectArray arguments) {
    (void)cls;
    pthread_mutex_lock(&lock);
    if (started) { pthread_mutex_unlock(&lock); fail(env, "JVM already launched; restart the desktop process"); return -1; }
    const char *name = (*env)->GetStringUTFChars(env, path, NULL);
    if (!name) { pthread_mutex_unlock(&lock); return -1; }
    void *library = dlopen(name, RTLD_NOW | RTLD_GLOBAL);
    (*env)->ReleaseStringUTFChars(env, path, name);
    if (!library) { pthread_mutex_unlock(&lock); fail(env, dlerror()); return -1; }
    jint (*create)(JavaVM **, void **, void *) = (jint (*)(JavaVM **, void **, void *))dlsym(library, "JNI_CreateJavaVM");
    if (!create) { pthread_mutex_unlock(&lock); fail(env, "Runtime has no JNI_CreateJavaVM"); return -1; }
    jsize count = (*env)->GetArrayLength(env, arguments);
    JavaVMOption *options = calloc((size_t)count + 1, sizeof(*options));
    if (!options) { pthread_mutex_unlock(&lock); fail(env, "No memory for JVM options"); return -1; }
    int valid = 1;
    for (jsize i = 0; i < count; i++) {
        jstring value = (jstring)(*env)->GetObjectArrayElement(env, arguments, i);
        if (!value) { valid = 0; break; }
        const char *utf = (*env)->GetStringUTFChars(env, value, NULL);
        if (!utf) { (*env)->DeleteLocalRef(env, value); valid = 0; break; }
        options[i].optionString = strdup(utf);
        (*env)->ReleaseStringUTFChars(env, value, utf);
        (*env)->DeleteLocalRef(env, value);
        if (!options[i].optionString) { valid = 0; break; }
    }
    if (!valid) {
        for (jsize i = 0; i < count; i++) free(options[i].optionString);
        free(options); pthread_mutex_unlock(&lock);
        if (!(*env)->ExceptionCheck(env)) fail(env, "Invalid JVM option or insufficient memory");
        return -1;
    }
    JavaVMInitArgs init = {JNI_VERSION_1_8, count, options, JNI_TRUE};
    JavaVM *vm = NULL;
    JNIEnv *jre = NULL;
    started = 1;
    pthread_mutex_unlock(&lock);
    jint result = create(&vm, (void **)&jre, &init);
    for (jsize i = 0; i < count; i++) free(options[i].optionString);
    free(options);
    if (result != JNI_OK) { fail(env, "JNI_CreateJavaVM failed; see runtime stderr"); return result; }
    jclass bootstrap = (*jre)->FindClass(jre, "dev/flashpocket/desktop/Bootstrap");
    if (!bootstrap) goto error;
    bootstrap_global = (*jre)->NewGlobalRef(jre, bootstrap);
    open_file_method = (*jre)->GetStaticMethodID(jre, bootstrap_global, "openFile", "(Ljava/lang/String;)V");
    if (!open_file_method) goto error;
    atomic_store_explicit(&hotspot_vm, vm, memory_order_release);
    jmethodID main = (*jre)->GetStaticMethodID(jre, bootstrap, "main", "([Ljava/lang/String;)V");
    if (!main) goto error;
    jclass string = (*jre)->FindClass(jre, "java/lang/String");
    if (!string) goto error;
    jobjectArray args = (*jre)->NewObjectArray(jre, 0, string, NULL);
    if (!args) goto error;
    (*jre)->CallStaticVoidMethod(jre, bootstrap, main, args);
    if ((*jre)->ExceptionCheck(jre)) goto error;
    (*vm)->DetachCurrentThread(vm);
    return JNI_OK;
error:;
    jthrowable cause = (*jre)->ExceptionOccurred(jre);
    (*jre)->ExceptionDescribe(jre);
    (*jre)->ExceptionClear(jre);
    char detail[2048] = "FFDec bootstrap failed; see runtime stderr";
    if (cause) {
        jclass throwable = (*jre)->GetObjectClass(jre, cause);
        jmethodID describe = (*jre)->GetMethodID(jre, throwable, "toString", "()Ljava/lang/String;");
        jstring message = describe ? (*jre)->CallObjectMethod(jre, cause, describe) : NULL;
        if (message && !(*jre)->ExceptionCheck(jre)) {
            const char *utf = (*jre)->GetStringUTFChars(jre, message, NULL);
            if (utf) { snprintf(detail, sizeof(detail), "FFDec bootstrap failed: %s", utf); (*jre)->ReleaseStringUTFChars(jre, message, utf); }
        }
        (*jre)->ExceptionClear(jre);
    }
    (*vm)->DetachCurrentThread(vm);
    fail(env, detail);
    return -1;
}

JNIEXPORT void JNICALL Java_dev_flashpocket_desktop_DesktopVM_openFile(
    JNIEnv *env, jclass cls, jstring path) {
    (void)cls;
    JavaVM *runtime_vm = atomic_load_explicit(&hotspot_vm, memory_order_acquire);
    if (runtime_vm == NULL || bootstrap_global == NULL || open_file_method == NULL) {
        fail(env, "FFDec is still starting; wait for its window and try again");
        return;
    }
    const char *utf = (*env)->GetStringUTFChars(env, path, NULL);
    if (!utf) return;
    JNIEnv *jre = NULL;
    jint state = (*runtime_vm)->GetEnv(runtime_vm, (void **)&jre, JNI_VERSION_1_8);
    int attached = 0;
    if (state == JNI_EDETACHED) {
        if ((*runtime_vm)->AttachCurrentThread(runtime_vm, (void **)&jre, NULL) != JNI_OK) {
            (*env)->ReleaseStringUTFChars(env, path, utf);
            fail(env, "Could not attach to the FFDec Java runtime");
            return;
        }
        attached = 1;
    } else if (state != JNI_OK) {
        (*env)->ReleaseStringUTFChars(env, path, utf);
        fail(env, "Could not access the FFDec Java runtime");
        return;
    }
    jstring runtime_path = (*jre)->NewStringUTF(jre, utf);
    (*env)->ReleaseStringUTFChars(env, path, utf);
    if (runtime_path) (*jre)->CallStaticVoidMethod(jre, bootstrap_global, open_file_method, runtime_path);
    if ((*jre)->ExceptionCheck(jre)) {
        (*jre)->ExceptionDescribe(jre);
        (*jre)->ExceptionClear(jre);
        fail(env, "FFDec could not queue the selected file");
    }
    if (runtime_path) (*jre)->DeleteLocalRef(jre, runtime_path);
    if (attached) (*runtime_vm)->DetachCurrentThread(runtime_vm);
}

JNIEXPORT jboolean JNICALL Java_dev_flashpocket_desktop_DesktopVM_isRunning(
    JNIEnv *env, jclass cls) {
    (void)env;
    (void)cls;
    return atomic_load_explicit(&hotspot_vm, memory_order_acquire) != NULL ? JNI_TRUE : JNI_FALSE;
}
