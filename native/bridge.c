// One owner thread submits tasks. The controller may call back on a separate Maa thread.
// Only an explicitly armed selected-app operation or a fresh authorized point can reach Java.
#include <MaaFramework/MaaAPI.h>
#include <jni.h>
#include <stdlib.h>
#include <stdio.h>
#include <string.h>
#include <pthread.h>

static MaaResource* resource;
static MaaController* controller;
static MaaTasker* tasker;
static uint8_t* frame;
static int width;
static JavaVM* vm;
static pthread_mutex_t action_lock = PTHREAD_MUTEX_INITIALIZER;
static jobject target;
static jmethodID apply;
static int32_t expected_x, expected_span, expected_y, expected_end_y, expected_duration;
static int consumed;

JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM* java_vm, void* reserved) {
    (void)reserved;
    vm = java_vm;
    return JNI_VERSION_1_6;
}
static MaaBool deliver(int32_t x, int32_t y, int32_t end_y, int32_t duration) {
    JNIEnv* env = NULL;
    jint rc = (*vm)->GetEnv(vm, (void**)&env, JNI_VERSION_1_6);
    if (rc == JNI_EDETACHED) {
#ifdef _WIN32
        if ((*vm)->AttachCurrentThread(vm, (void**)&env, NULL) != JNI_OK) return 0;
#else
        if ((*vm)->AttachCurrentThread(vm, &env, NULL) != JNI_OK) return 0;
#endif
    } else if (rc != JNI_OK) return 0;
    jobject local = NULL;
    jmethodID run = NULL;
    pthread_mutex_lock(&action_lock);
    if (target && !consumed && x >= expected_x && x < expected_x+expected_span && y == expected_y &&
        end_y == expected_end_y && duration == expected_duration) {
        local = (*env)->NewLocalRef(env, target);
        if (local) { run = apply; consumed = 1; }
    }
    pthread_mutex_unlock(&action_lock);
    MaaBool accepted = local && (*env)->CallBooleanMethod(env, local, run, (jint)x, (jint)y);
    if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionClear(env);
        accepted = 0; // Once entered, the Java result is authoritative. Never retry here.
    }
    if (local) (*env)->DeleteLocalRef(env, local);
    if (rc == JNI_EDETACHED) (*vm)->DetachCurrentThread(vm);
    return accepted;
}
static MaaBool launch(const char* intent, void* arg) {
    (void)arg;
    return intent && !strcmp(intent,"selected-game") && deliver(-1,-1,-1,0);
}
static MaaBool stop_selected(const char* intent, void* arg) {
    (void)arg;
    return intent && !strcmp(intent,"selected-game") && deliver(-2,-2,-2,0);
}
static MaaBool click(int32_t x, int32_t y, void* arg) {
    (void)arg;
    return x >= 0 && y >= 0 && deliver(x,y,y,0);
}
static MaaBool scroll_recipe(int32_t x, int32_t y, int32_t x2, int32_t y2, int32_t duration, void* arg) {
    (void)arg;
    return x == x2 && duration > 0 && deliver(x, y, y2, duration);
}
static MaaBool connected(void* arg) { (void)arg; return 1; }
static MaaControllerFeature features(void* arg) { (void)arg; return 0; }
static MaaBool uuid(void* arg, MaaStringBuffer* out) {
    (void)arg; return MaaStringBufferSet(out, "station-lab");
}
static MaaBool capture(void* arg, MaaImageBuffer* out) {
    (void)arg;
    return width && MaaImageBufferSetRawData(out, frame, width, 720, 16); // CV_8UC3
}
static const MaaCustomControllerCallbacks cb = {
    .connect=connected, .connected=connected, .request_uuid=uuid, .get_features=features, .screencap=capture,
    .start_app=launch, .stop_app=stop_selected, .click=click, .swipe=scroll_recipe
};
static void fail(JNIEnv* env, const char* message) {
    if (!(*env)->ExceptionCheck(env))
        (*env)->ThrowNew(env, (*env)->FindClass(env,"java/lang/IllegalStateException"),message);
}
static void shutdown_reader(void) {
    if (tasker) MaaTaskerDestroy(tasker);
    if (controller) MaaControllerDestroy(controller);
    if (resource) MaaResourceDestroy(resource);
    tasker=NULL; controller=NULL; resource=NULL; width=0;
    free(frame); frame=NULL;
}
static const char* init(const char* path) {
    MaaBool off=0, on=1;
    size_t limit=8;
    MaaLoggingLevel level=MaaLoggingLevel_Error;
    MaaGlobalSetOption(MaaGlobalOption_StdoutLevel,&level,sizeof(level));
    if (!MaaGlobalSetOption(MaaGlobalOption_SaveOnError,&off,sizeof(off)) ||
        !MaaGlobalSetOption(MaaGlobalOption_SaveDraw,&off,sizeof(off)) ||
        !MaaGlobalSetOption(MaaGlobalOption_RecoImageRaw,&off,sizeof(off)) ||
        !MaaGlobalSetOption(MaaGlobalOption_RecoImageDraws,&off,sizeof(off)) ||
        !MaaGlobalSetOption(MaaGlobalOption_RecoImageCacheLimit,&limit,sizeof(limit))) return "image cache options";
    resource=MaaResourceCreate();
    if (!resource || MaaResourceWait(resource,MaaResourcePostBundle(resource,path))!=MaaStatus_Succeeded) return "bundle";
    controller=MaaCustomControllerCreateV2(&cb,NULL,MAA_CUSTOM_CONTROLLER_ABI_VERSION,sizeof(cb));
    if (!controller) return "custom controller";
    if (MaaControllerWait(controller,MaaControllerPostConnection(controller))!=MaaStatus_Succeeded) return "connect";
    if (!MaaControllerSetOption(controller,MaaCtrlOption_ScreenshotUseRawSize,&on,sizeof(on))) return "raw size";
    tasker=MaaTaskerCreate();
    if (!tasker || !MaaTaskerBindResource(tasker,resource) || !MaaTaskerBindController(tasker,controller)) return "bind";
    frame=malloc(1920*720*3);
    return frame ? NULL : "frame allocation";
}
JNIEXPORT jstring JNICALL Java_local_delta_collector_MaaReader_open(JNIEnv* env,jclass type,jstring path) {
    (void)type;
    if (resource || controller || tasker || frame) { fail(env,"reader already open"); return NULL; }
    const char* p=(*env)->GetStringUTFChars(env,path,NULL);
    if (!p) return NULL;
    const char* error=init(p);
    (*env)->ReleaseStringUTFChars(env,path,p);
    if (error) { shutdown_reader(); fail(env,error); return NULL; }
    jstring version=(*env)->NewStringUTF(env,MaaVersion());
    if (!version) shutdown_reader();
    return version;
}
JNIEXPORT void JNICALL Java_local_delta_collector_MaaReader_bitmap(JNIEnv* env,jclass type,jintArray argb,jint w) {
    (void)type;
    width=0;
    if (!tasker || w<1280 || w>1920 || (*env)->GetArrayLength(env,argb)!=w*720) { fail(env,"canvas"); return; }
    if (!MaaTaskerClearCache(tasker)) { fail(env,"clear cache"); return; }
    jint* p=(*env)->GetIntArrayElements(env,argb,NULL);
    if (!p) return;
    for(int i=0;i<w*720;i++) {
        uint32_t value=(uint32_t)p[i];
        frame[i*3]=value&255;
        frame[i*3+1]=(value>>8)&255;
        frame[i*3+2]=(value>>16)&255;
    }
    (*env)->ReleaseIntArrayElements(env,argb,p,JNI_ABORT);
    width=w;
}
JNIEXPORT jlong JNICALL Java_local_delta_collector_MaaReader_postQuery(JNIEnv* env,jclass type,jstring entry,jstring param) {
    (void)type;
    if (!tasker || !width) { fail(env,"no frame"); return 0; }
    const char* e=(*env)->GetStringUTFChars(env,entry,NULL);
    if (!e) return 0;
    const char* p=(*env)->GetStringUTFChars(env,param,NULL);
    MaaTaskId id=p ? MaaTaskerPostTask(tasker,e,p) : MaaInvalidId;
    (*env)->ReleaseStringUTFChars(env,entry,e);
    if (p) (*env)->ReleaseStringUTFChars(env,param,p);
    return id;
}
JNIEXPORT jstring JNICALL Java_local_delta_collector_MaaReader_finishQuery(JNIEnv* env,jclass type,jlong id) {
    (void)type;
    if (!id || MaaTaskerWait(tasker,id)!=MaaStatus_Succeeded) { fail(env,"pipeline"); return NULL; }
    MaaNodeId ids[16];
    MaaSize n=16;
    MaaStatus status=0;
    if (!MaaTaskerGetTaskDetail(tasker,id,NULL,ids,&n,&status) || n==0 || n>16 || status!=MaaStatus_Succeeded) {
        fail(env,"node list"); return NULL;
    }
    MaaStringBuffer* name=MaaStringBufferCreate();
    MaaStringBuffer* json=MaaStringBufferCreate();
    MaaRecoId reco=0;
    MaaBool done=0, hit=0;
    MaaRect box={0};
    jstring result=NULL;
    if (name && json && MaaTaskerGetNodeDetail(tasker,ids[n-1],name,&reco,NULL,&done) && done &&
        MaaTaskerGetRecognitionDetail(tasker,reco,NULL,NULL,&hit,&box,json,NULL,NULL) && hit) {
        const char* node=MaaStringBufferGet(name);
        const char* detail=MaaStringBufferGet(json);
        if (node && detail) {
            const char* body=(!strcmp(node,"Timer") || !strcmp(node,"CraftText") ||
                              !strcmp(node,"NavStationTitle")) ? detail : "";
            int len=snprintf(NULL,0,"%s\n%d\n%d\n%s",node,box.x,box.y,body);
            char* line=len>0 ? malloc((size_t)len+1) : NULL;
            if (line) {
                snprintf(line,(size_t)len+1,"%s\n%d\n%d\n%s",node,box.x,box.y,body);
                result=(*env)->NewStringUTF(env,line);
                free(line);
            }
        }
    }
    if (name) MaaStringBufferDestroy(name);
    if (json) MaaStringBufferDestroy(json);
    if (!result) fail(env,"recognition detail");
    return result;
}
JNIEXPORT jint JNICALL Java_local_delta_collector_MaaReader_dispatch(JNIEnv* env,jclass type,jobject handler,jint x,jint y,jint end_y,jint duration,jint span) {
    (void)type;
    int start = x == -1 && y == -1;
    int stop = x == -2 && y == -2;
    if (!controller || !tasker || !handler || (!start && !stop && (x < 0 || x >= width || y < 0 || y >= 720)))
        return 0;
    if (span < 1 || span > 8 || ((start || stop || duration != 0) && span != 1) ||
            (!start && !stop && x+span>width)) return 0;
    if (duration != 0 && (start || stop || end_y < 0 || end_y >= 720 ||
            !((y == 165 && end_y == 640 && duration == 150) ||
              (y == 590 && end_y == 330 && duration == 750)))) return 0;
    jclass clazz = (*env)->GetObjectClass(env,handler);
    if (!clazz) return 0;
    jmethodID run = (*env)->GetMethodID(env,clazz,"apply","(II)Z");
    (*env)->DeleteLocalRef(env,clazz);
    if (!run) return 0;
    jobject global = (*env)->NewGlobalRef(env,handler);
    if (!global) return 0;
    pthread_mutex_lock(&action_lock);
    if (target) {
        pthread_mutex_unlock(&action_lock);
        (*env)->DeleteGlobalRef(env,global);
        return 0;
    }
    target=global; apply=run; expected_x=x; expected_y=y; consumed=0;
    expected_end_y=end_y; expected_duration=duration;expected_span=span;
    pthread_mutex_unlock(&action_lock);
    MaaStatus status;
    if (start || stop) {
        MaaCtrlId job=start ? MaaControllerPostStartApp(controller,"selected-game")
                            : MaaControllerPostStopApp(controller,"selected-game");
        status=MaaControllerWait(controller,job);
    } else if (duration > 0) {
        MaaCtrlId job=MaaControllerPostSwipe(controller,x,y,x,end_y,duration);
        status=MaaControllerWait(controller,job);
    } else {
        char patch[128];
        snprintf(patch,sizeof(patch),"{\"NavClick\":{\"target\":[%d,%d,%d,1],\"target_method\":\"Uniform\"}}",x,y,span);
        MaaTaskId job=MaaTaskerPostTask(tasker,"NavClick",patch);
        status=MaaTaskerWait(tasker,job);
    }
    pthread_mutex_lock(&action_lock);
    int called=consumed;
    target=NULL; apply=NULL;
    pthread_mutex_unlock(&action_lock);
    (*env)->DeleteGlobalRef(env,global);
    return !called ? 0 : (status==MaaStatus_Succeeded ? 1 : -1);
}
JNIEXPORT void JNICALL Java_local_delta_collector_MaaReader_release(JNIEnv* env,jclass type) {
    (void)env; (void)type; shutdown_reader();
}
