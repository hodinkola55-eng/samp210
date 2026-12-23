#include "jniutil.h"
#include "game/game.h"
extern CGame *pGame;

namespace {
struct ScopedJNIEnv {
    JNIEnv* env = nullptr;
    bool didAttach = false;

    ScopedJNIEnv() {
        if (!javaVM) return;
        jint res = javaVM->GetEnv((void**)&env, JNI_VERSION_1_6);
        if (res == JNI_EDETACHED) {
            if (javaVM->AttachCurrentThread(&env, nullptr) == JNI_OK) {
                didAttach = true;
            } else {
                env = nullptr;
            }
        } else if (res != JNI_OK) {
            env = nullptr;
        }
    }

    ~ScopedJNIEnv() {
        if (env && env->ExceptionCheck()) {
            env->ExceptionDescribe();
            env->ExceptionClear();
        }
        if (didAttach && javaVM) {
            javaVM->DetachCurrentThread();
        }
    }

    JNIEnv* get() const { return env; }
    explicit operator bool() const { return env != nullptr; }
};

jbyteArray MakeByteArray(JNIEnv* env, const char* str) {
    const char* safe = str ? str : "";
    jsize len = static_cast<jsize>(strlen(safe));
    jbyteArray arr = env->NewByteArray(len);
    if (!arr) return nullptr;
    if (len > 0) {
        env->SetByteArrayRegion(arr, 0, len, reinterpret_cast<const jbyte*>(safe));
    }
    return arr;
}
} // namespace

CJavaWrapper::CJavaWrapper(JNIEnv *env, jobject activity)
{
    if (!env || !activity)
    {
        FLog("CJavaWrapper: null env or activity");
        return;
    }

    this->activity = env->NewGlobalRef(activity);

    jclass clas = env->GetObjectClass(activity);
    if(!clas)
    {
        FLog("no clas");
        return;
    }

    s_showTab = env->GetMethodID(clas, "showTab", "()V");
    s_hideTab = env->GetMethodID(clas, "hideTab", "()V");
    s_clearTab = env->GetMethodID(clas, "clearTab", "()V");
    s_setTab = env->GetMethodID(clas, "setTab", "(ILjava/lang/String;II)V");

    s_showLoadingScreen = env->GetMethodID(clas, "showLoadingScreen", "()V");
    s_hideLoadingScreen = env->GetMethodID(clas, "hideLoadingScreen", "()V");
    s_updateLoadingScreen = env->GetMethodID(clas, "updateLoadingScreen", "(ILjava/lang/String;)V");

    s_setPauseState = env->GetMethodID(clas, "setPauseState", "(Z)V");

    s_ShowDialog = env->GetMethodID(clas, "showDialog", "(II[B[B[B[B)V");

    s_showInputLayout = env->GetMethodID(clas, "showKeyboard", "()V");
    s_hideInputLayout = env->GetMethodID(clas, "hideKeyboard", "()V");

    s_exitGame = env->GetMethodID(clas, "exitGame", "()V");

    s_showEditObject = env->GetMethodID(clas, "showEditObject", "()V");
    s_hideEditObject = env->GetMethodID(clas, "hideEditObject", "()V");

    s_setHudVisible = env->GetMethodID(clas, "setHudVisible", "(Z)V");
    s_showPauseMenu = env->GetMethodID(clas, "showPauseMenu", "(ZLjava/lang/String;I)V");
    s_showCleanMap = env->GetMethodID(clas, "showCleanMap", "(Z)V");
    s_updateMapStatus = env->GetMethodID(clas, "updateMapStatus", "(ZIIZ)V");
    s_positionTabletBar = env->GetMethodID(clas, "positionTabletBar", "(III)V");
    s_updateTabletProfile = env->GetMethodID(clas, "updateTabletProfile", "(IIILjava/lang/String;)V");
    s_updateHud = env->GetMethodID(clas, "updateHud", "(IIIIIIIIIIZIIIZZZIZZ)V");
    s_showHudNotify = env->GetMethodID(clas, "showHudNotify", "(Ljava/lang/String;Ljava/lang/String;I)V");
    s_showHudInteract = env->GetMethodID(clas, "showHudInteract", "(Ljava/lang/String;Ljava/lang/String;II)V");
    s_setHudExtras = env->GetMethodID(clas, "setHudExtras", "(IILjava/lang/String;)V");
    s_showAuthUI = env->GetMethodID(clas, "showAuthUI", "(Ljava/lang/String;)V");
    s_showAuthError = env->GetMethodID(clas, "showAuthError", "(Ljava/lang/String;)V");

    env->DeleteLocalRef(clas);
}

void CJavaWrapper::ShowKeyboard()
{
    ScopedJNIEnv jni;
    if (!jni || !activity || !s_showInputLayout) return;
    jni.get()->CallVoidMethod(activity, s_showInputLayout);
}

void CJavaWrapper::HideKeyboard()
{
    ScopedJNIEnv jni;
    if (!jni || !activity || !s_hideInputLayout) return;
    jni.get()->CallVoidMethod(activity, s_hideInputLayout);
}

void CJavaWrapper::ShowLoadingScreen()
{
    ScopedJNIEnv jni;
    if (!jni || !activity || !s_showLoadingScreen) return;
    jni.get()->CallVoidMethod(activity, s_showLoadingScreen);
}

void CJavaWrapper::HideLoadingScreen()
{
    ScopedJNIEnv jni;
    if (!jni || !activity || !s_hideLoadingScreen) return;
    jni.get()->CallVoidMethod(activity, s_hideLoadingScreen);
}

void CJavaWrapper::UpdateLoadingScreen(int percent, const char* text)
{
    ScopedJNIEnv jni;
    if (!jni || !activity || !s_updateLoadingScreen) return;
    JNIEnv* env = jni.get();
    jstring jText = env->NewStringUTF(text ? text : "");
    env->CallVoidMethod(activity, s_updateLoadingScreen, percent, jText);
    if (jText) env->DeleteLocalRef(jText);
}

void CJavaWrapper::SetPauseState(bool pause)
{
    ScopedJNIEnv jni;
    if (!jni || !activity || !s_setPauseState) return;
    jni.get()->CallVoidMethod(activity, s_setPauseState, pause);
}

void CJavaWrapper::SetTab(int id, char* names, int score, int pings)
{
    ScopedJNIEnv jni;
    if (!jni)
    {
        LOGI("No env");
        return;
    }
    if (!activity || !s_setTab) return;

    JNIEnv* env = jni.get();
    jclass strClass = env->FindClass("java/lang/String");
    if (!strClass) return;

    jmethodID ctorID = env->GetMethodID(strClass, "<init>", "([BLjava/lang/String;)V");
    if (!ctorID)
    {
        env->DeleteLocalRef(strClass);
        return;
    }

    jstring encoding = env->NewStringUTF("UTF-8");
    jbyteArray bytes = MakeByteArray(env, names);
    jstring str1 = nullptr;
    if (encoding && bytes)
    {
        str1 = static_cast<jstring>(env->NewObject(strClass, ctorID, bytes, encoding));
        if (str1 && !env->ExceptionCheck())
        {
            env->CallVoidMethod(activity, s_setTab, id, str1, score, pings);
        }
    }

    if (str1) env->DeleteLocalRef(str1);
    if (bytes) env->DeleteLocalRef(bytes);
    if (encoding) env->DeleteLocalRef(encoding);
    env->DeleteLocalRef(strClass);
}

void CJavaWrapper::ShowTab()
{
    ScopedJNIEnv jni;
    if (!jni || !activity || !s_showTab) return;
    jni.get()->CallVoidMethod(activity, s_showTab);
}

void CJavaWrapper::HideTab()
{
    ScopedJNIEnv jni;
    if (!jni || !activity || !s_hideTab) return;
    jni.get()->CallVoidMethod(activity, s_hideTab);
}

void CJavaWrapper::ClearTab()
{
    ScopedJNIEnv jni;
    if (!jni || !activity || !s_clearTab) return;
    jni.get()->CallVoidMethod(activity, s_clearTab);
}

void CJavaWrapper::ShowDialog(int dialogStyle, int dialogID, char* title, char* text, char* button1, char* button2)
{
    ScopedJNIEnv jni;
    if (!jni)
    {
        FLog("No env");
        return;
    }
    if (!activity || !s_ShowDialog) return;

    JNIEnv* env = jni.get();
    jbyteArray jstrTitle = MakeByteArray(env, title);
    jbyteArray jstrText = MakeByteArray(env, text);
    jbyteArray jstrButton1 = MakeByteArray(env, button1);
    jbyteArray jstrButton2 = MakeByteArray(env, button2);

    if (jstrTitle && jstrText && jstrButton1 && jstrButton2 && !env->ExceptionCheck())
    {
        env->CallVoidMethod(activity, s_ShowDialog, dialogID, dialogStyle, jstrTitle, jstrText, jstrButton1, jstrButton2);
    }

    if (jstrTitle) env->DeleteLocalRef(jstrTitle);
    if (jstrText) env->DeleteLocalRef(jstrText);
    if (jstrButton1) env->DeleteLocalRef(jstrButton1);
    if (jstrButton2) env->DeleteLocalRef(jstrButton2);
}

void CJavaWrapper::exitGame()
{
    ScopedJNIEnv jni;
    if (!jni)
    {
        FLog("No env");
        return;
    }
    if (!activity || !s_exitGame) return;
    jni.get()->CallVoidMethod(this->activity, this->s_exitGame);
}

void CJavaWrapper::ShowEditObject()
{
    ScopedJNIEnv jni;
    if (!jni)
    {
        FLog("No env");
        return;
    }
    if (!activity || !s_showEditObject) return;
    jni.get()->CallVoidMethod(this->activity, this->s_showEditObject);
}

void CJavaWrapper::HideEditObject()
{
    ScopedJNIEnv jni;
    if (!jni)
    {
        FLog("No env");
        return;
    }
    if (!activity || !s_hideEditObject) return;
    jni.get()->CallVoidMethod(this->activity, this->s_hideEditObject);
}

void CJavaWrapper::SetHudVisible(bool visible)
{
    ScopedJNIEnv jni;
    if (!jni || !activity || !s_setHudVisible) return;
    jni.get()->CallVoidMethod(this->activity, this->s_setHudVisible, visible ? JNI_TRUE : JNI_FALSE);
}

void CJavaWrapper::ShowPauseMenu(bool show, const char* nick, int playerId)
{
    ScopedJNIEnv jni;
    if (!jni || !activity || !s_showPauseMenu) return;
    JNIEnv* env = jni.get();
    jstring jnick = env->NewStringUTF(nick ? nick : "");
    if (jnick && !env->ExceptionCheck())
    {
        env->CallVoidMethod(this->activity, this->s_showPauseMenu, show ? JNI_TRUE : JNI_FALSE, jnick, playerId);
    }
    if (jnick) env->DeleteLocalRef(jnick);
}

void CJavaWrapper::ShowCleanMap(bool show)
{
    ScopedJNIEnv jni;
    if (!jni || !activity || !s_showCleanMap) return;
    jni.get()->CallVoidMethod(this->activity, this->s_showCleanMap, show ? JNI_TRUE : JNI_FALSE);
}

void CJavaWrapper::UpdateMapStatus(bool hasTarget, int targetKind, int distanceMeters, bool hasWaypoint)
{
    ScopedJNIEnv jni;
    if (!jni || !activity || !s_updateMapStatus) return;
    jni.get()->CallVoidMethod(this->activity, this->s_updateMapStatus,
        hasTarget ? JNI_TRUE : JNI_FALSE, targetKind, distanceMeters, hasWaypoint ? JNI_TRUE : JNI_FALSE);
}

void CJavaWrapper::PositionTabletBar(int centerX, int bottomY, int radius)
{
    ScopedJNIEnv jni;
    if (!jni || !activity || !s_positionTabletBar) return;
    jni.get()->CallVoidMethod(this->activity, this->s_positionTabletBar, centerX, bottomY, radius);
}

void CJavaWrapper::UpdateTabletProfile(int level, int xp, int xpMax, const char* family)
{
    ScopedJNIEnv jni;
    if (!jni || !activity || !s_updateTabletProfile) return;
    JNIEnv* env = jni.get();
    jstring jfam = family ? env->NewStringUTF(family) : nullptr;
    if (!env->ExceptionCheck())
    {
        env->CallVoidMethod(this->activity, this->s_updateTabletProfile, level, xp, xpMax, jfam);
    }
    if (jfam) env->DeleteLocalRef(jfam);
}

void CJavaWrapper::UpdateHud(
    int hp,
    int armour,
    int money,
    int wanted,
    int weaponId,
    int ammoClip,
    int ammoTotal,
    int online,
    int playerId,
    int ping,
    bool inVehicle,
    int speed,
    int gear,
    int carHp,
    bool engineOn,
    bool lightsOn,
    bool locked,
    int mileage,
    bool aimActive,
    bool nearVehicle)
{
    ScopedJNIEnv jni;
    if (!jni || !activity || !s_updateHud) return;
    jni.get()->CallVoidMethod(
        this->activity,
        this->s_updateHud,
        hp, armour, money, wanted,
        weaponId, ammoClip, ammoTotal,
        online, playerId, ping,
        inVehicle ? JNI_TRUE : JNI_FALSE,
        speed, gear, carHp,
        engineOn ? JNI_TRUE : JNI_FALSE,
        lightsOn ? JNI_TRUE : JNI_FALSE,
        locked ? JNI_TRUE : JNI_FALSE,
        mileage,
        aimActive ? JNI_TRUE : JNI_FALSE,
        nearVehicle ? JNI_TRUE : JNI_FALSE);
}

void CJavaWrapper::ShowHudNotify(const char* title, const char* text, int type)
{
    ScopedJNIEnv jni;
    if (!jni || !activity || !s_showHudNotify) return;
    JNIEnv* env = jni.get();
    jstring jt = env->NewStringUTF(title ? title : "");
    jstring jm = env->NewStringUTF(text ? text : "");
    if (jt && jm && !env->ExceptionCheck())
    {
        env->CallVoidMethod(this->activity, this->s_showHudNotify, jt, jm, type);
    }
    if (jt) env->DeleteLocalRef(jt);
    if (jm) env->DeleteLocalRef(jm);
}

void CJavaWrapper::ShowHudInteract(const char* keyLabel, const char* text, int padKeyId, int durationMs)
{
    ScopedJNIEnv jni;
    if (!jni || !activity || !s_showHudInteract) return;
    JNIEnv* env = jni.get();
    jstring jk = env->NewStringUTF(keyLabel ? keyLabel : "");
    jstring jt = env->NewStringUTF(text ? text : "");
    if (jk && jt && !env->ExceptionCheck())
    {
        env->CallVoidMethod(this->activity, this->s_showHudInteract, jk, jt, padKeyId, durationMs);
    }
    if (jk) env->DeleteLocalRef(jk);
    if (jt) env->DeleteLocalRef(jt);
}

void CJavaWrapper::SetHudExtras(int hunger, int fuel, const char* bonusText)
{
    ScopedJNIEnv jni;
    if (!jni || !activity || !s_setHudExtras) return;
    JNIEnv* env = jni.get();
    jstring jb = bonusText ? env->NewStringUTF(bonusText) : nullptr;
    if (!env->ExceptionCheck())
    {
        env->CallVoidMethod(this->activity, this->s_setHudExtras, hunger, fuel, jb);
    }
    if (jb) env->DeleteLocalRef(jb);
}

static jstring MakeUtf8JString(JNIEnv* env, const char* str)
{
    jclass strClass = env->FindClass("java/lang/String");
    if (!strClass) return nullptr;
    jmethodID ctorID = env->GetMethodID(strClass, "<init>", "([BLjava/lang/String;)V");
    jstring encoding = env->NewStringUTF("UTF-8");
    jbyteArray bytes = MakeByteArray(env, str);
    jstring result = nullptr;
    if (ctorID && encoding && bytes && !env->ExceptionCheck())
    {
        result = static_cast<jstring>(env->NewObject(strClass, ctorID, bytes, encoding));
    }
    if (bytes) env->DeleteLocalRef(bytes);
    if (encoding) env->DeleteLocalRef(encoding);
    env->DeleteLocalRef(strClass);
    return result;
}

void CJavaWrapper::ShowAuthUI(const char* jsonUtf8)
{
    ScopedJNIEnv jni;
    if (!jni || !activity || !s_showAuthUI) return;
    JNIEnv* env = jni.get();
    jstring jJson = MakeUtf8JString(env, jsonUtf8 ? jsonUtf8 : "{}");
    if (jJson && !env->ExceptionCheck())
    {
        env->CallVoidMethod(this->activity, this->s_showAuthUI, jJson);
    }
    if (jJson) env->DeleteLocalRef(jJson);
}

void CJavaWrapper::ShowAuthError(const char* errorUtf8)
{
    ScopedJNIEnv jni;
    if (!jni || !activity || !s_showAuthError) return;
    JNIEnv* env = jni.get();
    jstring jErr = MakeUtf8JString(env, errorUtf8 ? errorUtf8 : "");
    if (jErr && !env->ExceptionCheck())
    {
        env->CallVoidMethod(this->activity, this->s_showAuthError, jErr);
    }
    if (jErr) env->DeleteLocalRef(jErr);
}
