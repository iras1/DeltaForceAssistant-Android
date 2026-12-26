#include <jni.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <dlfcn.h>
#include <onnxruntime_c_api.h>

// One recognizer per reader.
typedef struct {
    const OrtApi *api;
    void *library;
    OrtEnv *env;
    OrtSession *session;
    OrtMemoryInfo *memory;
    OrtAllocator *allocator;
    char *input, *output;
} Reader;

static void dispose(Reader *r) {
    if (!r) return;
    const OrtApi *a = r->api;
    if (r->input) r->allocator->Free(r->allocator, r->input);
    if (r->output) r->allocator->Free(r->allocator, r->output);
    if (r->memory) a->ReleaseMemoryInfo(r->memory);
    if (r->session) a->ReleaseSession(r->session);
    if (r->env) a->ReleaseEnv(r->env);
    dlclose(r->library);
    free(r);
}

static void error(JNIEnv *env, const char *why) {
    if (!(*env)->ExceptionCheck(env)) {
        jclass type = (*env)->FindClass(env, "java/io/IOException");
        if (type) (*env)->ThrowNew(env, type, why);
    }
}
#define TRY(expr) do { OrtStatus *s=(expr); if(s){error(env,a->GetErrorMessage(s));a->ReleaseStatus(s);goto done;} } while(0)

JNIEXPORT jlong JNICALL Java_local_delta_bridge_OcrModel_create(
        JNIEnv *env, jclass type, jbyteArray model, jintArray geometry) {
    (void)type;
    // Threads that ran the model still call its thread-local destructors when they exit.
    void *library=dlopen("libonnxruntime.so",RTLD_NOW|RTLD_LOCAL|RTLD_NODELETE);
    if(!library){error(env,"OCR runtime unavailable");return 0;}
    const OrtApiBase *(*base)(void)=dlsym(library,"OrtGetApiBase");
    const OrtApi *a=base?base()->GetApi(ORT_API_VERSION):NULL;
    if(!a){dlclose(library);error(env,"OCR runtime API unavailable");return 0;}
    Reader *r=calloc(1,sizeof(*r));
    if(!r){dlclose(library);error(env,"OCR allocation");return 0;}
    r->library=library;
    r->api=a;
    OrtSessionOptions *opts=NULL;
    OrtTypeInfo *info=NULL;
    const OrtTensorTypeAndShapeInfo *shape=NULL;
    jbyte *bytes=NULL;
    int64_t dims[4];
    jlong result=0;
    TRY(a->CreateEnv(ORT_LOGGING_LEVEL_WARNING,"legacy",&r->env));
    TRY(a->CreateSessionOptions(&opts));
    TRY(a->SetIntraOpNumThreads(opts,4));
    bytes=(*env)->GetByteArrayElements(env,model,NULL);
    if(!bytes)goto done;
    TRY(a->CreateSessionFromArray(r->env,bytes,(*env)->GetArrayLength(env,model),opts,&r->session));
    TRY(a->GetAllocatorWithDefaultOptions(&r->allocator));
    TRY(a->SessionGetInputName(r->session,0,r->allocator,&r->input));
    TRY(a->SessionGetOutputName(r->session,0,r->allocator,&r->output));
    TRY(a->CreateCpuMemoryInfo(OrtArenaAllocator,OrtMemTypeDefault,&r->memory));
    TRY(a->SessionGetInputTypeInfo(r->session,0,&info));
    TRY(a->CastTypeInfoToTensorInfo(info,&shape));
    if(!shape){error(env,"OCR input tensor");goto done;}
    TRY(a->GetDimensions(shape,dims,4));
    if(dims[2]>512 || dims[3]>4096){error(env,"OCR input size");goto done;}
    jint size[2]={(jint)(dims[2]>0?dims[2]:48),(jint)dims[3]};
    (*env)->SetIntArrayRegion(env,geometry,0,2,size);
    if(!(*env)->ExceptionCheck(env))result=(jlong)(intptr_t)r;
done:
    if(bytes)(*env)->ReleaseByteArrayElements(env,model,bytes,JNI_ABORT);
    if(info)a->ReleaseTypeInfo(info);
    if(opts)a->ReleaseSessionOptions(opts);
    if(!result)dispose(r);
    return result;
}

JNIEXPORT jintArray JNICALL Java_local_delta_bridge_OcrModel_infer(
        JNIEnv *env,jclass type,jlong handle,jfloatArray pixels,jint h,jint w) {
    (void)type;
    Reader *r=(Reader*)(intptr_t)handle;
    if(!r || h<=0 || w<=0 || 3LL*h*w!=(*env)->GetArrayLength(env,pixels)){
        error(env,"OCR input");return NULL;
    }
    const OrtApi *a=r->api;
    OrtValue *input=NULL,*output=NULL;
    OrtTensorTypeAndShapeInfo *shape=NULL;
    const int64_t size[]={1,3,h,w};
    int64_t dims[3];
    jintArray result=NULL;
    jint *indices=NULL;
    void *raw=NULL;
    ONNXTensorElementDataType element;
    jfloat *data=(*env)->GetFloatArrayElements(env,pixels,NULL);
    if(!data)return NULL;
    TRY(a->CreateTensorWithDataAsOrtValue(r->memory,data,3ULL*h*w*sizeof(float),size,4,
                                          ONNX_TENSOR_ELEMENT_DATA_TYPE_FLOAT,&input));
    const OrtValue *inputs[]={input};
    const char *names[]={r->input},*outputs[]={r->output};
    TRY(a->Run(r->session,NULL,names,inputs,1,outputs,1,&output));
    TRY(a->GetTensorTypeAndShape(output,&shape));
    TRY(a->GetTensorElementType(shape,&element));
    TRY(a->GetDimensions(shape,dims,3));
    if(element!=ONNX_TENSOR_ELEMENT_DATA_TYPE_FLOAT || dims[0]!=1 || dims[1]<1 ||
       dims[1]>4096 || dims[2]<1 || dims[2]>100000){error(env,"OCR output");goto done;}
    TRY(a->GetTensorMutableData(output,&raw));
    // Best class of every step, followed by its probability as float bits.
    indices=malloc(2*(size_t)dims[1]*sizeof(*indices));
    if(!indices){error(env,"OCR indices");goto done;}
    for(int t=0;t<dims[1];t++){
        const float *row=(float*)raw+t*dims[2];
        int best=0;
        for(int i=1;i<dims[2];i++)if(row[i]>row[best])best=i;
        indices[t]=best;
        memcpy(&indices[dims[1]+t],&row[best],sizeof(jint));
    }
    result=(*env)->NewIntArray(env,(jsize)(2*dims[1]));
    if(result)(*env)->SetIntArrayRegion(env,result,0,(jsize)(2*dims[1]),indices);
done:
    free(indices);
    if(shape)a->ReleaseTensorTypeAndShapeInfo(shape);
    if(output)a->ReleaseValue(output);
    if(input)a->ReleaseValue(input);
    (*env)->ReleaseFloatArrayElements(env,pixels,data,JNI_ABORT);
    return result;
}
JNIEXPORT void JNICALL Java_local_delta_bridge_OcrModel_dispose(JNIEnv *env,jclass type,jlong handle) {
    (void)env;(void)type;dispose((Reader*)(intptr_t)handle);
}
