#include <jni.h>
#include <atomic>
#include <cmath>
#include <pthread.h>
#include <syscall.h>

#include "main.h"
#include "game/game.h"
#include "net/netgame.h"
#include "gui/gui.h"
#include "playertags.h"
#include "audiostream.h"
#include "java/jniutil.h"
#include <dlfcn.h>
#include "StackTrace.h"

// voice
#include "voice_new/Plugin.h"

#include "vendor/armhook/patch.h"
#include "vendor/str_obfuscator/str_obfuscator.hpp"

#include "settings.h"

#include "crashlytics.h"

/*
Peerapol Unarak
*/

JavaVM* javaVM;

char* g_pszStorage = nullptr;

UI* pUI = nullptr;
CGame *pGame = nullptr;

CNetGame *pNetGame = nullptr;
CPlayerTags* pPlayerTags = nullptr;
CSnapShotHelper* pSnapShotHelper = nullptr;
CAudioStream* pAudioStream = nullptr;
CJavaWrapper* pJavaWrapper = nullptr;
CSettings* pSettings = nullptr;
//CVoice* pVoice = nullptr;

MaterialTextGenerator* pMaterialTextGenerator = nullptr;

bool bDebug = false;
bool bGameInited = false;
bool bNetworkInited = false;

uintptr_t g_libGTASA = 0x00;
uintptr_t g_libSAMP = 0x00;

void ApplyGlobalPatches();
void ApplyPatches_level0();
void ApplyMultiTouchPatches();
void InstallGlobalHooks();
void InstallSpecialHooks();
void InitRenderWareFunctions();
void FLog(const char* fmt, ...);
//void MyLog(const char* fmt, ...);

int work = 0;

void ReadSettingFile()
{
	/*char path[255] = { 0 };
	//sprintf(path, "%ssamp.set", g_pszStorage);
	sprintf(path, "%sNickName.ini", g_pszStorage);

	FILE* fp = fopen(path, "r");
	if (fp == NULL) return;

	char buf[1024];

	// nickname
	if (fgets(buf, 1024, fp) != NULL) {
		buf[strcspn(buf, "\n\r")] = 0;
		strcpy(g_nick, buf);
	}

	fclose(fp);*/

	pSettings = new CSettings();

	firebase::crashlytics::SetUserId(pSettings->Get().szNickName);
}

int hashing(const char* str) {
	int hashing = 5381;
	int c;
	while (c = *str++) {
		hashing = ((hashing << 5) + hashing) + c; /* hash * 33 + c */
		if (hashing < 0) hashing = 100;
	}
	if (hashing < 0) hashing = 100;
	return hashing;
}

void DoDebugLoop()
{
	// ...
}

void DoDebugStuff()
{
	// ...

	RwMatrix mat = pGame->FindPlayerPed()->m_pPed->GetMatrix().ToRwMatrix();
	
	for (int i = 0; i < 100; i++)
	{
		CPlayerPed* ped = pGame->NewPlayer(i, mat.pos.x + i, mat.pos.y, mat.pos.z, 0.0f, false, false);
		//ped->SetCollisionChecking(false);
		//ped->SetGravityProcessing(false);
	}
}
struct sigaction act_old{};
struct sigaction act1_old{};
struct sigaction act2_old{};
struct sigaction act3_old{};

static volatile sig_atomic_t g_inCrashHandler = 0;

extern int g_iLastProcessedSkinCollision, g_iLastProcessedEntityCollision, g_iLastRenderedObject;
extern uintptr_t g_dwLastRetAddrCrash;

static struct sigaction* GetOldAction(int signum)
{
	switch (signum)
	{
		case SIGSEGV: return &act_old;
		case SIGABRT: return &act1_old;
		case SIGFPE:  return &act2_old;
		case SIGBUS:  return &act3_old;
		default:      return nullptr;
	}
}

static void CrashSignalHandler(int signum, siginfo_t* info, void* contextPtr)
{
	if (__sync_lock_test_and_set(&g_inCrashHandler, 1))
	{
		signal(signum, SIG_DFL);
		if (signum == SIGABRT) raise(signum);
		return;
	}

	CStackTrace::writeCrashReport(signum, info, contextPtr);

	struct sigaction* oldAct = GetOldAction(signum);
	if (oldAct)
	{
		if ((oldAct->sa_flags & SA_SIGINFO) && oldAct->sa_sigaction != nullptr)
		{
			oldAct->sa_sigaction(signum, info, contextPtr);
			__sync_lock_release(&g_inCrashHandler);
			return;
		}
		if (oldAct->sa_handler != SIG_DFL && oldAct->sa_handler != SIG_IGN && oldAct->sa_handler != nullptr)
		{
			oldAct->sa_handler(signum);
			__sync_lock_release(&g_inCrashHandler);
			return;
		}
		sigaction(signum, oldAct, nullptr);
	}
	else
	{
		signal(signum, SIG_DFL);
	}

	__sync_lock_release(&g_inCrashHandler);
	if (signum == SIGABRT) raise(signum);
}

static std::atomic<int> g_pendingCarCmds{0};
static std::atomic<bool> g_pendingCycleWeapon{false};

extern int g_iLocalWantedLevel;
void SetAimToggleState(bool enabled);
bool IsAimToggleActive();
void ProcessAimControlOnGameThread();

void DoInitStuff()
{
	if (bGameInited == false)
	{
		pPlayerTags = new CPlayerTags();
		pSnapShotHelper = new CSnapShotHelper();
		pMaterialTextGenerator = new MaterialTextGenerator();
		pAudioStream = new CAudioStream();
		pAudioStream->Initialize();

		pUI->splashscreen()->setVisible(false);
		pUI->chat()->setVisible(true);
		pUI->buttonpanel()->setVisible(true);

		pGame->Initialize();
		pGame->SetMaxStats();
		pGame->ToggleThePassingOfTime(false);

		// voice
		/*LogVoice("[dbg:samp:load] : module loading...");

		for (const auto& loadCallback : Samp::loadCallbacks) {
			if (loadCallback != nullptr) {
				loadCallback();
			}
		}

		Samp::loadStatus = true;*/

		LogVoice("[dbg:samp:load] : module loaded");

		if (bDebug)
		{
            CCamera& TheCamera = *reinterpret_cast<CCamera*>(g_libGTASA + (VER_x32 ? 0x00951FA8 : 0xBBA8D0));
            //TheCamera.Restore();
            CCamera::SetBehindPlayer();
			pGame->DisplayHUD(true);
			pGame->EnableClock(false);

			DoDebugStuff();
		}

		if (pJavaWrapper) pJavaWrapper->SetHudVisible(true);
		bGameInited = true;
	}

	if (!bNetworkInited && !bDebug)
	{
		//ReadSettingFile();
		const char* szHost = (pSettings && pSettings->Get().szHost[0] != '\0')
			? pSettings->Get().szHost
			: "188.127.241.74";
		int iPort = (pSettings && pSettings->Get().iPort > 0)
			? pSettings->Get().iPort
			: 3428;
		FLog("Connecting to %s:%d as %s", szHost, iPort, pSettings ? pSettings->Get().szNickName : "unknown");
		pNetGame = new CNetGame(szHost, iPort, pSettings->Get().szNickName, pSettings->Get().szPassword);
		bNetworkInited = true;

        FLog("DoInitStuff end");
	}
}

extern "C" {
	JNIEXPORT void JNICALL Java_com_samp_mobile_game_SAMP_initializeSAMP(JNIEnv *pEnv, jobject thiz)
	{
		pJavaWrapper = new CJavaWrapper(pEnv, thiz);

	}
	JNIEXPORT void JNICALL Java_com_samp_mobile_game_SAMP_onInputEnd(JNIEnv *pEnv, jobject thiz, jbyteArray str)
	{
		if(pUI)
		{
			pUI->keyboard()->sendForGB(pEnv, thiz, str);
		}
	}
	JNIEXPORT void JNICALL Java_com_samp_mobile_game_SAMP_onEventBackPressed(JNIEnv *pEnv, jobject thiz)
	{
		if(pJavaWrapper)
		{
			pJavaWrapper->HideKeyboard();
		}
	}
	JNIEXPORT void JNICALL Java_com_samp_mobile_game_SAMP_nativeSetAimState(JNIEnv* pEnv, jobject thiz, jboolean enabled)
	{
		SetAimToggleState(enabled == JNI_TRUE);
	}
	JNIEXPORT void JNICALL Java_com_samp_mobile_game_SAMP_nativeCycleWeapon(JNIEnv* pEnv, jobject thiz)
	{
		g_pendingCycleWeapon.store(true);
	}
	JNIEXPORT void JNICALL Java_com_samp_mobile_game_SAMP_nativeToggleEngine(JNIEnv* pEnv, jobject thiz)
	{
		g_pendingCarCmds.fetch_or(1);
	}
	JNIEXPORT void JNICALL Java_com_samp_mobile_game_SAMP_nativeToggleLights(JNIEnv* pEnv, jobject thiz)
	{
		g_pendingCarCmds.fetch_or(2);
	}
	JNIEXPORT void JNICALL Java_com_samp_mobile_game_SAMP_nativeToggleLock(JNIEnv* pEnv, jobject thiz)
	{
		g_pendingCarCmds.fetch_or(4);
	}
	JNIEXPORT void JNICALL Java_com_samp_mobile_game_ui_dialog_DialogManager_sendDialogResponse(JNIEnv* pEnv, jobject thiz, jint i3, jint i, jint i2, jbyteArray str)
	{
		if(!pEnv || !str) return;

		jboolean isCopy = JNI_FALSE;
		jbyte* pMsg = pEnv->GetByteArrayElements(str, &isCopy);
		if(!pMsg) return;

		jsize length = pEnv->GetArrayLength(str);
		std::string szStr(reinterpret_cast<char*>(pMsg), length > 0 ? static_cast<size_t>(length) : 0);

		pEnv->ReleaseByteArrayElements(str, pMsg, JNI_ABORT);

		if(pNetGame) {
			pNetGame->SendDialogResponse(i, i3, i2, (char*)szStr.c_str());
			//pGame->FindPlayerPed()->TogglePlayerControllableWithoutLock(true);
		}
	}
}

static void UpdateHudTelemetry()
{
	if (!pJavaWrapper || !pGame || !bGameInited) return;

	uint32_t now = GetTickCount();
	static bool s_hasSent = false;
	static uint32_t s_lastTick = 0;
	if (s_hasSent && (now - s_lastTick) < 100) return;

	uint32_t dtMs = s_hasSent ? (now - s_lastTick) : 0;
	if (dtMs > 500) dtMs = 500;
	s_lastTick = now;

	CPlayerPed* pPed = pGame->FindPlayerPed();
	if (!pPed || !pPed->m_pPed) return;

	int hp = static_cast<int>(pPed->GetHealth() + 0.5f);
	if (hp < 0) hp = 0;
	if (hp > 100) hp = 100;

	int armour = static_cast<int>(pPed->GetArmour() + 0.5f);
	if (armour < 0) armour = 0;
	if (armour > 100) armour = 100;

	int money = pGame->GetLocalMoney();
	int wanted = g_iLocalWantedLevel;
	if (wanted < 0) wanted = 0;
	if (wanted > 5) wanted = 5;

	int weaponId = 0;
	int ammoClip = 0;
	int ammoTotal = 0;
	CWeapon* pSlot = pPed->GetCurrentWeaponSlot();
	if (pSlot)
	{
		weaponId = static_cast<int>(pSlot->dwType);
		ammoClip = static_cast<int>(pSlot->dwAmmoInClip);
		ammoTotal = static_cast<int>(pSlot->dwAmmo);
	}

	int online = 1;
	if (pNetGame && pNetGame->GetPlayerPool())
	{
		online = pNetGame->GetPlayerPool()->GetTotalPlayers();
	}

	bool inVehicle = pPed->IsInVehicle();
	int speed = 0;
	int gear = 0;
	int carHp = 100;
	bool engineOn = false;
	bool lightsOn = false;
	bool locked = false;
	int mileage = 0;

	static CVehicleGTA* s_lastVeh = nullptr;
	static double s_mileageMeters = 0.0;

	if (inVehicle)
	{
		CVehicleGTA* pVeh = pPed->GetGtaVehicle();
		if (pVeh)
		{
			if (pVeh != s_lastVeh)
			{
				s_lastVeh = pVeh;
				s_mileageMeters = 0.0;
			}
			CVector& v = pVeh->GetMoveSpeed();
			float speedUnits = sqrtf(v.x * v.x + v.y * v.y + v.z * v.z);
			float speedKmh = speedUnits * 180.0f;
			speed = static_cast<int>(speedKmh + 0.5f);
			if (speed < 0) speed = 0;

			if (dtMs > 0)
			{
				s_mileageMeters += static_cast<double>(speedUnits * 50.0f) * (static_cast<double>(dtMs) * 0.001);
			}
			mileage = static_cast<int>(s_mileageMeters / 1000.0);

			if (speed <= 0) gear = 0;
			else if (pVeh->m_nCurrentGear == 0) gear = -1;
			else gear = static_cast<int>(pVeh->m_nCurrentGear);

			float rawHp = (pVeh->fHealth - 250.0f) / 7.5f;
			if (rawHp < 0.0f) rawHp = 0.0f;
			if (rawHp > 100.0f) rawHp = 100.0f;
			carHp = static_cast<int>(rawHp + 0.5f);

			engineOn = pVeh->m_nVehicleFlags.bEngineOn != 0;
			lightsOn = pVeh->m_nVehicleFlags.bLightsOn != 0;
			locked = static_cast<int>(pVeh->m_nDoorLock) >= 2;

			CVehicle* pSampVeh = pPed->GetCurrentVehicle();
			if (pSampVeh)
			{
				if (pSampVeh->m_bDoorsLocked || pSampVeh->m_bIsLocked) locked = true;
			}
		}
	}
	else
	{
		s_lastVeh = nullptr;
		s_mileageMeters = 0.0;
	}

	bool aimActive = IsAimToggleActive();

	struct HudSnapshot {
		int hp, armour, money, wanted, weaponId, ammoClip, ammoTotal, online;
		bool inVehicle;
		int speed, gear, carHp;
		bool engineOn, lightsOn, locked;
		int mileage;
		bool aimActive;
		bool operator==(const HudSnapshot&) const = default;
	};
	static HudSnapshot s_prev{};
	HudSnapshot cur{
		hp, armour, money, wanted, weaponId, ammoClip, ammoTotal, online,
		inVehicle, speed, gear, carHp, engineOn, lightsOn, locked, mileage, aimActive
	};

	if (!s_hasSent || !(cur == s_prev))
	{
		s_prev = cur;
		s_hasSent = true;
		pJavaWrapper->UpdateHud(
			hp, armour, money, wanted, weaponId, ammoClip, ammoTotal, online,
			inVehicle, speed, gear, carHp, engineOn, lightsOn, locked, mileage, aimActive);
	}
}

static void ProcessPendingHudActions()
{
	if (g_pendingCycleWeapon.exchange(false) && pGame)
	{
		CPlayerPed* pPed = pGame->FindPlayerPed();
		if (pPed && pPed->m_pPed && !pPed->IsInVehicle())
		{
			int curSlot = static_cast<int>(pPed->m_pPed->m_nActiveWeaponSlot);
			if (curSlot < 0 || curSlot >= 13) curSlot = 0;
			for (int offset = 1; offset <= 12; ++offset)
			{
				int idx = (curSlot + offset) % 13;
				CWeapon& w = pPed->m_pPed->m_aWeapons[idx];
				bool hasWeapon = (idx == 0) || (w.dwType != 0 && (static_cast<int>(w.dwType) <= 15 || static_cast<int>(w.dwType) == 46 || w.dwAmmo > 0 || w.dwAmmoInClip > 0));
				if (hasWeapon)
				{
					CHook::CallFunction<void>(g_libGTASA + (VER_x32 ? 0x0 : 0x59B7B0), pPed->m_pPed, idx);
					break;
				}
			}
		}
	}

	int cmds = g_pendingCarCmds.exchange(0);
	if (cmds && pNetGame)
	{
		if (cmds & 1) pNetGame->SendChatCommand("/en");
		if (cmds & 2) pNetGame->SendChatCommand("/light");
		if (cmds & 4) pNetGame->SendChatCommand("/lk");
	}
}

void MainLoop()
{
	if (!pGame || pGame->bIsGameExiting) return;

	DoInitStuff();

	if (bDebug) {
		DoDebugLoop();
	}

	if (pNetGame) {
		pNetGame->Process();
	}

	if (pAudioStream) {
		pAudioStream->Process();
	}

	ProcessPendingHudActions();
	ProcessAimControlOnGameThread();
	UpdateHudTelemetry();
}

void InitGui()
{
	// new voice
	//Plugin::OnPluginLoad();
	//Plugin::OnSampLoad();

	std::string font_path = string_format("%sSAMP/fonts/%s", g_pszStorage, FONT_NAME);
	pUI = new UI(ImVec2(RsGlobal->maximumWidth, RsGlobal->maximumHeight), font_path.c_str());
	pUI->initialize();
	pUI->performLayout();
}

#include "game/multitouch.h"
#include "armhook/patch.h"
#include "util/CUtil.h"
void SetUpGLHooks();
jint JNI_OnLoad(JavaVM* vm, void* reserved)
{
	javaVM = vm;
	LOGI("SA-MP library loaded! Build time: " __DATE__ " " __TIME__);

	g_libGTASA = CUtil::FindLib("libGTASA.so");
	if (g_libGTASA == 0x00) {
		LOGE("libGTASA.so address was not found! ");
		return JNI_VERSION_1_6;
	}

	g_libSAMP = CUtil::FindLib("libsamp.so");
	if (g_libSAMP == 0x00) {
		LOGE("libsamp.so address was not found! ");
		return JNI_VERSION_1_6;
	}

	firebase::crashlytics::Initialize();

	uintptr_t libgtasa = CUtil::FindLib("libGTASA.so");
	uintptr_t libsamp = CUtil::FindLib("libsamp.so");
	uintptr_t libc = CUtil::FindLib("libc.so");

	FLog("libGTASA.so: 0x%lx", static_cast<unsigned long>(libgtasa));
	FLog("libsamp.so: 0x%lx", static_cast<unsigned long>(libsamp));
	FLog("libc.so: 0x%lx", static_cast<unsigned long>(libc));

	char str[100];

	snprintf(str, sizeof(str), "0x%lx", static_cast<unsigned long>(libgtasa));
	firebase::crashlytics::SetCustomKey("libGTASA.so", str);

	snprintf(str, sizeof(str), "0x%lx", static_cast<unsigned long>(libsamp));
	firebase::crashlytics::SetCustomKey("libsamp.so", str);

	snprintf(str, sizeof(str), "0x%lx", static_cast<unsigned long>(libc));
	firebase::crashlytics::SetCustomKey("libc.so", str);

	CHook::InitHookStuff();
	InstallSpecialHooks();
	ApplyPatches_level0();
    //SetUpGLHooks();
    InitRenderWareFunctions();
    MultiTouch::initialize();

	pGame = new CGame();

	//pVoice = new CVoice();
	//pVoice->Initialize(VOICE_FREQUENCY, CODEC_FREQUENCY, VOICE_SENDRRATE);

	//pthread_t thread;
	//pthread_create(&thread, 0, Init, 0);

	struct sigaction act{};
	act.sa_sigaction = CrashSignalHandler;
	sigemptyset(&act.sa_mask);
	act.sa_flags = SA_SIGINFO | SA_ONSTACK;
	sigaction(SIGSEGV, &act, &act_old);
	sigaction(SIGABRT, &act, &act1_old);
	sigaction(SIGFPE, &act, &act2_old);
	sigaction(SIGBUS, &act, &act3_old);
		
	return JNI_VERSION_1_6;
}

uint32_t GetTickCount()
{
    return CTimer::m_snTimeInMillisecondsNonClipped;
}	

void FLog(const char* fmt, ...)
{
	char buffer[0xFF];
	static FILE* flLog = nullptr;
	const char* pszStorage = g_pszStorage;


	if (flLog == nullptr && pszStorage != nullptr)
	{
		sprintf(buffer, "%s/samp_log.txt", pszStorage);
		//LOGI("buffer: %s", buffer);
		flLog = fopen(buffer, "a");
	}

	memset(buffer, 0, sizeof(buffer));

	va_list arg;
	va_start(arg, fmt);
	vsnprintf(buffer, sizeof(buffer), fmt, arg);
	va_end(arg);

	LOGI("%s", buffer);
	firebase::crashlytics::Log(buffer);

	if (flLog == nullptr) return;
	fprintf(flLog, "%s\n", buffer);
	fflush(flLog);

	return;
}

void ChatLog(const char* fmt, ...)
{
	char buffer[0xFF];
	static FILE* flLog = nullptr;
	const char* pszStorage = g_pszStorage;


	if (flLog == nullptr && pszStorage != nullptr)
	{
		sprintf(buffer, "%s/chat_log.txt", pszStorage);
		flLog = fopen(buffer, "a");
	}

	memset(buffer, 0, sizeof(buffer));

	va_list arg;
	va_start(arg, fmt);
	vsnprintf(buffer, sizeof(buffer), fmt, arg);
	va_end(arg);

	if (flLog == nullptr) return;
	fprintf(flLog, "%s\n", buffer);
	fflush(flLog);

	return;
}

void MyLog(const char* fmt, ...)
{
	char buffer[0xFF];
	static FILE* flLog = nullptr;
	const char* pszStorage = g_pszStorage;


	if (flLog == nullptr && pszStorage != nullptr)
	{
		sprintf(buffer, "%s/samp_log.txt", pszStorage);
		//LOGI("buffer: %s", buffer);
		flLog = fopen(buffer, "a");
	}

	memset(buffer, 0, sizeof(buffer));

	va_list arg;
	va_start(arg, fmt);
	vsnprintf(buffer, sizeof(buffer), fmt, arg);
	va_end(arg);

	if (flLog == nullptr) return;
	fprintf(flLog, "%s\n", buffer);
	fflush(flLog);

	return;
}

void MyLog2(const char* fmt, ...)
{
	char buffer[0xFF];
	static FILE* flLog = nullptr;
	const char* pszStorage = g_pszStorage;


	if (flLog == nullptr && pszStorage != nullptr)
	{
		sprintf(buffer, "%s/samp_log.txt", pszStorage);
		//LOGI("buffer: %s", buffer);
		flLog = fopen(buffer, "a");
	}

	memset(buffer, 0, sizeof(buffer));

	va_list arg;
	va_start(arg, fmt);
	vsnprintf(buffer, sizeof(buffer), fmt, arg);
	va_end(arg);

	if (pUI) pUI->chat()->addDebugMessage(buffer);

	if (flLog == nullptr) return;
	fprintf(flLog, "%s\n", buffer);
	fflush(flLog);
	return;
}

void LogVoice(const char* fmt, ...)
{
	char buffer[0xFF];
	static FILE* flLog = nullptr;
	const char* pszStorage = g_pszStorage;

	if (flLog == nullptr && pszStorage != nullptr)
	{
		sprintf(buffer, "%sSAMP/%s", pszStorage, SV::kLogFileName);
		flLog = fopen(buffer, "w");
	}

	memset(buffer, 0, sizeof(buffer));

	va_list arg;
	va_start(arg, fmt);
	vsnprintf(buffer, sizeof(buffer), fmt, arg);
	va_end(arg);

	__android_log_write(ANDROID_LOG_INFO, "AXL", buffer);

	if (flLog == nullptr) return;
	fprintf(flLog, "%s\n", buffer);
	fflush(flLog);

	return;
}