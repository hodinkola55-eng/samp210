#pragma once

#include "main.h"

#define EXCEPTION_CHECK(env) \
	if ((env)->ExceptionCheck()) \
	{ \
		(env)->ExceptionDescribe(); \
		(env)->ExceptionClear(); \
		return; \
	}

class CJavaWrapper
{
public:
    CJavaWrapper(JNIEnv *env, jobject activity);
    ~CJavaWrapper();
    
    void SetPauseState(bool pause);
    void ShowLoadingScreen();
    void HideLoadingScreen();
    void UpdateLoadingScreen(int percent, const char* text);
    void ShowTab();
    void HideTab();
    void SetTab(int id, char* names, int score, int pings);
    void ClearTab();
    
    void ShowKeyboard();
    void HideKeyboard();

	void exitGame();

    jbyteArray as_byte_array(unsigned char* buf, int len) {
        if (!javaVM || len < 0) return nullptr;
        JNIEnv* p = nullptr;
        if (javaVM->GetEnv((void**)&p, JNI_VERSION_1_6) != JNI_OK || !p) return nullptr;
        jbyteArray array = p->NewByteArray(len);
        if (!array) return nullptr;
        if (buf && len > 0) {
            p->SetByteArrayRegion(array, 0, len, reinterpret_cast<jbyte*>(buf));
        }
        return array;
    }

    void ShowDialog(int dialogStyle, int dialogID, char* title, char* text, char* button1, char* button2);

    void ShowEditObject();
    void HideEditObject();

    void SetHudVisible(bool visible);
    void ShowPauseMenu(bool show, const char* nick, int playerId);
    void ShowCleanMap(bool show);
    void UpdateMapStatus(bool hasTarget, int targetKind, int distanceMeters, bool hasWaypoint);
    void PositionTabletBar(int centerX, int bottomY, int radius);
    void UpdateTabletProfile(int level, int xp, int xpMax, const char* family);
    void UpdateHud(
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
        bool nearVehicle);
    void ShowHudNotify(const char* title, const char* text, int type);
    void ShowHudInteract(const char* keyLabel, const char* text, int padKeyId, int durationMs);
    void SetHudExtras(int hunger, int fuel, const char* bonusText);
    void ShowAuthUI(const char* jsonUtf8);
    void ShowAuthError(const char* errorUtf8);
    void ShowFamilyUI(const char* jsonUtf8);
    void ShowAdminUI(const char* jsonUtf8);
    void ShowEconUI(const char* jsonUtf8);

    jobject activity = nullptr;
    jmethodID s_setPauseState = nullptr;
    jmethodID s_showLoadingScreen = nullptr;
    jmethodID s_hideLoadingScreen = nullptr;
    jmethodID s_updateLoadingScreen = nullptr;
    jmethodID s_ShowDialog = nullptr;
    jmethodID s_showTab = nullptr;
    jmethodID s_setTab = nullptr;
    jmethodID s_clearTab = nullptr;
    jmethodID s_hideTab = nullptr;
    jmethodID s_showInputLayout = nullptr;
    jmethodID s_hideInputLayout = nullptr;
    jmethodID s_exitGame = nullptr;
    jmethodID s_showEditObject = nullptr;
    jmethodID s_hideEditObject = nullptr;
    jmethodID s_setHudVisible = nullptr;
    jmethodID s_showPauseMenu = nullptr;
    jmethodID s_showCleanMap = nullptr;
    jmethodID s_updateMapStatus = nullptr;
    jmethodID s_positionTabletBar = nullptr;
    jmethodID s_updateTabletProfile = nullptr;
    jmethodID s_updateHud = nullptr;
    jmethodID s_showHudNotify = nullptr;
    jmethodID s_showHudInteract = nullptr;
    jmethodID s_setHudExtras = nullptr;
    jmethodID s_showAuthUI = nullptr;
    jmethodID s_showAuthError = nullptr;
    jmethodID s_showFamilyUI = nullptr;
    jmethodID s_showAdminUI = nullptr;
    jmethodID s_showEconUI = nullptr;
};