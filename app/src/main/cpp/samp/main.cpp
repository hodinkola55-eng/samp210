#include <jni.h>
#include <atomic>
#include <cmath>
#include <cstring>
#include <ctime>
#include <deque>
#include <mutex>
#include <string>
#include <utility>
#include <vector>
#include <pthread.h>
#include <syscall.h>

#include "main.h"
#include "game/game.h"
#include "game/Widgets/WidgetGta.h"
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

static void ResetSignalToDefault(int signum)
{
	struct sigaction dfl{};
	dfl.sa_handler = SIG_DFL;
	sigemptyset(&dfl.sa_mask);
	dfl.sa_flags = 0;
	sigaction(signum, &dfl, nullptr);
}

static void CrashSignalHandler(int signum, siginfo_t* info, void* contextPtr)
{
	if (__sync_lock_test_and_set(&g_inCrashHandler, 1))
	{
		ResetSignalToDefault(signum);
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
		ResetSignalToDefault(signum);
	}

	__sync_lock_release(&g_inCrashHandler);
	if (signum == SIGABRT) raise(signum);
}

#include "game/TimeCycle.h"
#include "game/Timer.h"
#include "game/GraphicsTweaks.h"

static std::atomic<int> g_pendingCarCmds{0};
static std::atomic<int> g_pendingAimState{-1};
static std::atomic<bool> g_pendingCycleWeapon{false};
static std::atomic<bool> g_pendingEnterPassenger{false};
static std::atomic<int> g_pendingPadKey{-1};
static std::atomic<bool> g_pendingApplySettings{false};
static std::atomic<int> g_pendingPauseAction{0}; // 1=open_tablet, 2=resume, 3=map_open, 4=map_close, 5=exit
static std::atomic<bool> g_bAppBackgrounded{false};
static std::atomic<int64_t> g_uIgnoreAutoMapUntilMs{0};
static int64_t NowMonotonicMs();

bool ShouldSuppressAutoMap() {
	if (g_bAppBackgrounded.load(std::memory_order_acquire)) return true;
	int64_t until = g_uIgnoreAutoMapUntilMs.load(std::memory_order_acquire);
	if (until > 0 && NowMonotonicMs() < until) return true;
	return false;
}
static std::atomic<bool> g_bShowHouseIcons{true};
static std::atomic<int> g_pendingMapZoom{0};
static std::atomic<bool> g_pendingMapRecenter{false};
static std::atomic<bool> g_pendingMapClearWp{false};
static std::atomic<int> g_pendingSkinId{-1};
static std::atomic<int> g_pendingSkinRetries{0};
static std::atomic<int> g_pendingSkinYawX100{0};
static std::atomic<int> g_pendingChatVis{-1};
static std::atomic<bool> g_pendingSkinYawReset{false};
static std::atomic<bool> g_authOverlayOpen{false};
static std::atomic<bool> g_familyOverlayOpen{false};
static std::atomic<int> g_pendingFamilyLock{-1};
static std::atomic<int> g_adminOverlayMode{0}; // 0=hidden, 1=spec (non-blocking + chat visible), 2=modal (/rep, /apanel)
static std::atomic<int> g_pendingAdminLock{-1};
static std::atomic<bool> g_econOverlayOpen{false};
static std::atomic<int> g_pendingEconLock{-1};
static bool s_skinYawInited = false;
static float s_skinPreviewYaw = 0.0f;
static std::mutex g_authQueueMutex;
static std::vector<std::pair<uint32_t, std::string>> g_pendingAuthPackets;

std::atomic<bool> g_bCustomPauseOpen{false};
std::atomic<bool> g_bCustomMapOpen{false};
static bool g_bMapAssetsLoaded = false;

static inline uint16_t ClampU16Color(float v) {
	if (v < 0.0f) return 0;
	if (v > 255.0f) return 255;
	return static_cast<uint16_t>(v + 0.5f);
}

static inline float ClampFloat(float v, float lo, float hi) {
	if (v < lo) return lo;
	if (v > hi) return hi;
	return v;
}

static inline int ClampInt(int v, int lo, int hi) {
	if (v < lo) return lo;
	if (v > hi) return hi;
	return v;
}

static void SetMobileSetting(int idx, int val) {
#if !VER_x32
	if (idx < 0 || idx >= 37 || !g_libGTASA) return;
	auto* pVal = reinterpret_cast<int32_t*>(g_libGTASA + 0x8BEB38 + static_cast<uintptr_t>(idx) * 0x28 + 0x10);
	*pVal = val;
#else
	(void)idx; (void)val;
#endif
}

void ApplyFPSPatch(uint8_t fps);

void ApplyAllEngineSettings() {
	if (!pSettings || !g_libGTASA) return;
	stSettings& s = pSettings->Get();

	int res = ClampInt(s.iResolution, 50, 100);
	int dd = ClampInt(s.iDrawDistance, 30, 100);
	int sh = ClampInt(s.iShadows, 0, 2);
	int carRef = ClampInt(s.iCarReflections, 0, 3);
	int fx = ClampInt(s.iFxQuality, 0, 3);
	int bri = ClampInt(s.iBrightness, 20, 100);
	int sens = ClampInt(s.iSensitivity, 10, 100);
	int steer = ClampInt(s.iSteeringMode, 0, 2);
	int sfx = s.bMute ? 0 : ClampInt(s.iSfxVolume, 0, 100);
	int mus = s.bMute ? 0 : ClampInt(s.iMusicVolume, 0, 100);
	int fps = ClampInt(s.iFPSCount, 20, 144);

	SetMobileSetting(0, fx);            // MOB_VS
	SetMobileSetting(1, res);           // MOB_RES
	SetMobileSetting(2, dd);            // MOB_DD
	SetMobileSetting(3, steer);         // FEC_STE
	SetMobileSetting(5, sh);            // MOB_SH
	SetMobileSetting(6, s.bAutoAim ? 0 : 1); // MOB_TAR (0=lock-on, 1=free)
	SetMobileSetting(7, carRef);        // CAR_REF
	SetMobileSetting(10, 0);            // CAR_CAM_HEIGHT (0=low behind car 1.3, 1=high 3.0)
	SetMobileSetting(11, sfx);          // FEA_SFX
	SetMobileSetting(12, mus);          // FEA_MUS
	SetMobileSetting(15, s.bInvertY ? 1 : 0); // FEC_ILU
	SetMobileSetting(16, bri);          // FED_BRI
	SetMobileSetting(25, sens);         // MOB_JYX
	SetMobileSetting(26, sens);         // MOB_JYY
	SetMobileSetting(27, sens);         // MOB_TW1
	SetMobileSetting(28, sens);         // MOB_TW2
	SetMobileSetting(29, s.bVibration ? 1 : 0); // MOB_VIB
	SetMobileSetting(31, sens);         // MOB_MSX
	SetMobileSetting(32, sens);         // MOB_MSY

#if !VER_x32
	// Fx_c::SetFxQuality
	uintptr_t g_fx = *reinterpret_cast<uintptr_t*>(g_libGTASA + 0xA062A8);
	if (g_fx) {
		CHook::CallFunction<void>(g_libGTASA + 0x436B44, g_fx, fx);
	}

	// CAudioEngine volumes (0..64)
	uintptr_t audioEngine = g_libGTASA + 0xBB65F8;
	int8_t sfx64 = static_cast<int8_t>((sfx * 64) / 100);
	int8_t mus64 = static_cast<int8_t>((mus * 64) / 100);
	CHook::CallFunction<void>(g_libGTASA + 0x49B314, audioEngine, sfx64);
	CHook::CallFunction<void>(g_libGTASA + 0x49B2F4, audioEngine, mus64);

	// Camera mouse/touch sensitivity scalars
	float sensScale = 0.0012f + (static_cast<float>(sens) / 100.0f) * 0.0055f;
	*reinterpret_cast<float*>(g_libGTASA + 0xBBB680) = sensScale;
	*reinterpret_cast<float*>(g_libGTASA + 0xBBB684) = s.bInvertY ? -sensScale : sensScale;
#endif

	ApplyFPSPatch(static_cast<uint8_t>(fps));
	GraphicsTweaks::ApplyPresetSettings();
	FLog("Engine settings applied: preset=%d res=%d dd=%d sh=%d carRef=%d fx=%d atmo=%d sens=%d sfx=%d mus=%d mute=%d fps=%d",
		s.iGfxPreset, res, dd, sh, carRef, fx, s.iAtmosphere, sens, sfx, mus, s.bMute ? 1 : 0, fps);
}

void ApplyVisualEnhancer() {
	if (!pSettings || g_bCustomMapOpen.load()) return;
	const stSettings& s = pSettings->Get();
	CColourSet& c = CTimeCycle::m_CurrentColours;

	// Draw distance & fog pushback — kill muddy fog soup across day, evening, and night!
	float ddNorm = ClampFloat(static_cast<float>(s.iDrawDistance) / 100.0f, 0.30f, 1.0f);
	float farScale = 0.70f + ddNorm * 0.90f; // 0.97x..1.60x
	c.m_fFarClip = ClampFloat(c.m_fFarClip * farScale, 420.0f, 2100.0f);
	c.m_fFogStart = ClampFloat(c.m_fFarClip * (0.58f + ddNorm * 0.24f), 260.0f, c.m_fFarClip * 0.88f);
	c.m_fLodDistMult = ClampFloat(c.m_fLodDistMult * (0.85f + ddNorm * 0.55f), 0.8f, 2.3f);

	// Smooth time-of-day factor so NIGHT genuinely feels like DARK midnight, not bright day!
	uint8_t curHr = 12, curMin = 0;
#if !VER_x32
	curHr = *reinterpret_cast<uint8_t*>(g_libGTASA + 0xBBBC1A);
	curMin = *reinterpret_cast<uint8_t*>(g_libGTASA + 0xBBBC1B);
#endif
	if (pNetGame && pNetGame->m_pNetSet && pNetGame->m_pNetSet->byteWorldTime_Hour <= 23) {
		if (curHr == 12 && curMin == 0 && pNetGame->m_pNetSet->byteWorldTime_Hour != 12) {
			curHr = pNetGame->m_pNetSet->byteWorldTime_Hour;
			curMin = pNetGame->m_pNetSet->byteWorldTime_Minute;
		}
	}
	float tHr = static_cast<float>(curHr % 24) + static_cast<float>(curMin % 60) / 60.0f;
	float nightFactor = 0.0f;
	if (tHr >= 21.0f || tHr < 5.0f) nightFactor = 1.0f;
	else if (tHr >= 18.0f) nightFactor = (tHr - 18.0f) / 3.0f;
	else if (tHr < 7.5f) nightFactor = 1.0f - (tHr - 5.0f) / 2.5f;
	float duskFactor = 0.0f;
	if (tHr >= 17.0f && tHr < 21.0f) duskFactor = 1.0f - fabsf(tHr - 19.0f) / 2.0f;
	else if (tHr >= 5.0f && tHr < 8.5f) duskFactor = 1.0f - fabsf(tHr - 6.75f) / 1.75f;

	// Shadow contrast
	if (s.iShadows <= 0) {
		c.m_nShadowStrength = 0;
		c.m_nLightShadowStrength = 0;
		c.m_nPoleShadowStrength = 0;
	} else if (s.iShadows == 2) {
		c.m_nShadowStrength = ClampU16Color(c.m_nShadowStrength * 1.32f);
		c.m_nLightShadowStrength = ClampU16Color(c.m_nLightShadowStrength * 1.25f);
	}

	// Brightness nudge
	float briMult = 0.78f + (ClampFloat(static_cast<float>(s.iBrightness), 20.0f, 100.0f) / 100.0f) * 0.44f;
	float boost = ClampFloat(static_cast<float>(s.iColorBoost) / 100.0f, 0.0f, 1.0f);

	if (s.iAtmosphere == 1) {
		// Cinema: deeper contrast, warm sun highlights, crisp cool-blue zenith sky
		float amb = 0.90f * briMult;
		float dir = (1.10f + 0.22f * boost) * briMult;
		c.m_fAmbientRed = ClampFloat(c.m_fAmbientRed * amb * 1.02f, 0.0f, 255.0f);
		c.m_fAmbientGreen = ClampFloat(c.m_fAmbientGreen * amb * 0.98f, 0.0f, 255.0f);
		c.m_fAmbientBlue = ClampFloat(c.m_fAmbientBlue * amb * 0.94f, 0.0f, 255.0f);
		c.m_fAmbientBeforeBrightnessRed = ClampFloat(c.m_fAmbientBeforeBrightnessRed * dir * 1.08f, 0.0f, 255.0f);
		c.m_fAmbientBeforeBrightnessGreen = ClampFloat(c.m_fAmbientBeforeBrightnessGreen * dir * 1.01f, 0.0f, 255.0f);
		c.m_fAmbientBeforeBrightnessBlue = ClampFloat(c.m_fAmbientBeforeBrightnessBlue * dir * 0.90f, 0.0f, 255.0f);

		c.m_nSkyTopRed = ClampU16Color(c.m_nSkyTopRed * (0.78f - 0.10f * boost));
		c.m_nSkyTopGreen = ClampU16Color(c.m_nSkyTopGreen * (0.94f + 0.04f * boost));
		c.m_nSkyTopBlue = ClampU16Color(c.m_nSkyTopBlue * (1.14f + 0.16f * boost) + 10.0f * boost);
		c.m_nSkyBottomRed = ClampU16Color(c.m_nSkyBottomRed * 1.06f + 6.0f * boost);
		c.m_nSkyBottomBlue = ClampU16Color(c.m_nSkyBottomBlue * 0.98f);

		c.m_fSpriteBrightness = ClampFloat(c.m_fSpriteBrightness * (1.15f + 0.20f * boost), 0.1f, 3.0f);
		c.m_fLightsOnGroundBrightness = ClampFloat(c.m_fLightsOnGroundBrightness * (1.18f + 0.22f * boost), 0.1f, 3.5f);
		c.m_fWaterGreen = ClampFloat(c.m_fWaterGreen * 1.08f, 0.0f, 255.0f);
		c.m_fWaterBlue = ClampFloat(c.m_fWaterBlue * (1.12f + 0.10f * boost), 0.0f, 255.0f);
		c.m_fIllumination = ClampFloat(c.m_fIllumination * (1.06f + 0.12f * boost), 0.5f, 2.0f);
		c.m_vRedGrade.x = ClampFloat(c.m_vRedGrade.x + 0.06f * boost, 0.5f, 1.6f);
		c.m_vBlueGrade.z = ClampFloat(c.m_vBlueGrade.z + 0.04f * boost, 0.5f, 1.6f);
	} else if (s.iAtmosphere == 2) {
		// Winter Twilight (1:1 match to reference screenshot):
		// Soft lavender-periwinkle zenith, blush-pink horizon haze, crisp frosty cool ambient & clean depth fog
		float amb = (1.06f + 0.06f * boost) * briMult;
		float dir = (1.05f + 0.10f * boost) * briMult;
		c.m_fAmbientRed = ClampFloat(c.m_fAmbientRed * amb * 0.99f + 16.0f * (1.0f - nightFactor), 0.0f, 255.0f);
		c.m_fAmbientGreen = ClampFloat(c.m_fAmbientGreen * amb * 1.00f + 14.0f * (1.0f - nightFactor), 0.0f, 255.0f);
		c.m_fAmbientBlue = ClampFloat(c.m_fAmbientBlue * amb * 1.09f + 26.0f * (1.0f - nightFactor), 0.0f, 255.0f);
		c.m_fAmbientBeforeBrightnessRed = ClampFloat(c.m_fAmbientBeforeBrightnessRed * dir * 1.03f, 0.0f, 255.0f);
		c.m_fAmbientBeforeBrightnessGreen = ClampFloat(c.m_fAmbientBeforeBrightnessGreen * dir * 0.99f, 0.0f, 255.0f);
		c.m_fAmbientBeforeBrightnessBlue = ClampFloat(c.m_fAmbientBeforeBrightnessBlue * dir * 1.05f, 0.0f, 255.0f);

		float dayBlend = 1.0f - nightFactor;
		c.m_nSkyTopRed = ClampU16Color(c.m_nSkyTopRed * nightFactor + (170.0f) * dayBlend);
		c.m_nSkyTopGreen = ClampU16Color(c.m_nSkyTopGreen * nightFactor + (178.0f) * dayBlend);
		c.m_nSkyTopBlue = ClampU16Color(c.m_nSkyTopBlue * nightFactor + (222.0f) * dayBlend);
		c.m_nSkyBottomRed = ClampU16Color(c.m_nSkyBottomRed * nightFactor + (236.0f + 8.0f * duskFactor) * dayBlend);
		c.m_nSkyBottomGreen = ClampU16Color(c.m_nSkyBottomGreen * nightFactor + (206.0f) * dayBlend);
		c.m_nSkyBottomBlue = ClampU16Color(c.m_nSkyBottomBlue * nightFactor + (219.0f) * dayBlend);

		// Soft dreamy atmospheric haze pulling distant trees/fences smoothly into blush-lavender horizon
		c.m_fFogStart = ClampFloat(48.0f + 16.0f * (1.0f - duskFactor), 32.0f, c.m_fFarClip * 0.55f);
		c.m_fWaterRed = ClampFloat(c.m_fWaterRed * 1.05f, 0.0f, 255.0f);
		c.m_fWaterGreen = ClampFloat(c.m_fWaterGreen * 1.04f, 0.0f, 255.0f);
		c.m_fWaterBlue = ClampFloat(c.m_fWaterBlue * 1.14f, 0.0f, 255.0f);
		c.m_fSpriteBrightness = ClampFloat(c.m_fSpriteBrightness * (1.10f + 0.14f * boost), 0.1f, 2.8f);
		c.m_fLightsOnGroundBrightness = ClampFloat(c.m_fLightsOnGroundBrightness * (1.08f + 0.14f * boost), 0.1f, 3.0f);
		c.m_fIllumination = ClampFloat(c.m_fIllumination * (1.04f + 0.08f * boost), 0.5f, 1.85f);
		c.m_vRedGrade.x = ClampFloat(c.m_vRedGrade.x + 0.03f * boost, 0.5f, 1.6f);
		c.m_vBlueGrade.z = ClampFloat(c.m_vBlueGrade.z + 0.07f * boost, 0.5f, 1.6f);
	} else if (s.iAtmosphere == 3) {
		// Clean Emerald-Night: crisp cool tones, glowing headlights & lamps
		float amb = 0.84f * briMult;
		c.m_fAmbientRed = ClampFloat(c.m_fAmbientRed * amb * 0.86f, 0.0f, 255.0f);
		c.m_fAmbientGreen = ClampFloat(c.m_fAmbientGreen * amb * 1.04f, 0.0f, 255.0f);
		c.m_fAmbientBlue = ClampFloat(c.m_fAmbientBlue * amb * 1.14f, 0.0f, 255.0f);
		c.m_nSkyTopRed = ClampU16Color(c.m_nSkyTopRed * 0.72f);
		c.m_nSkyTopGreen = ClampU16Color(c.m_nSkyTopGreen * 0.96f);
		c.m_nSkyTopBlue = ClampU16Color(c.m_nSkyTopBlue * 1.22f + 10.0f * boost);
		c.m_fSpriteBrightness = ClampFloat(c.m_fSpriteBrightness * (1.30f + 0.30f * boost), 0.1f, 3.5f);
		c.m_fLightsOnGroundBrightness = ClampFloat(c.m_fLightsOnGroundBrightness * (1.35f + 0.30f * boost), 0.1f, 4.0f);
		c.m_vGreenGrade.y = ClampFloat(c.m_vGreenGrade.y + 0.05f * boost, 0.5f, 1.6f);
		c.m_vBlueGrade.z = ClampFloat(c.m_vBlueGrade.z + 0.10f * boost, 0.5f, 1.6f);
	} else {
		// Vanilla + user brightness only
		if (fabsf(briMult - 1.0f) > 0.02f) {
			c.m_fAmbientRed = ClampFloat(c.m_fAmbientRed * briMult, 0.0f, 255.0f);
			c.m_fAmbientGreen = ClampFloat(c.m_fAmbientGreen * briMult, 0.0f, 255.0f);
			c.m_fAmbientBlue = ClampFloat(c.m_fAmbientBlue * briMult, 0.0f, 255.0f);
		}
	}

	// Clamp Atrium timecyc.dat's overbright Amb_Obj (220,212,130) and Dir (255,255,255) so peds
	// never clip to pure white (opengl.cpp multiplies Ambient*1.5 and adds DirBackLight on High/Ultra).
	float briNorm = ClampFloat((static_cast<float>(s.iBrightness) - 20.0f) / 80.0f, 0.0f, 1.0f);
	float dayObjCap = 118.0f + 18.0f * briNorm;
	float dayDirCap = 136.0f + 22.0f * briNorm;
	c.m_fAmbientRed_Obj   = ClampFloat(c.m_fAmbientRed_Obj,   0.0f, dayObjCap);
	c.m_fAmbientGreen_Obj = ClampFloat(c.m_fAmbientGreen_Obj, 0.0f, dayObjCap);
	c.m_fAmbientBlue_Obj  = ClampFloat(c.m_fAmbientBlue_Obj,  0.0f, dayObjCap);
	c.m_fAmbientBeforeBrightnessRed   = ClampFloat(c.m_fAmbientBeforeBrightnessRed,   0.0f, dayDirCap);
	c.m_fAmbientBeforeBrightnessGreen = ClampFloat(c.m_fAmbientBeforeBrightnessGreen, 0.0f, dayDirCap);
	c.m_fAmbientBeforeBrightnessBlue  = ClampFloat(c.m_fAmbientBeforeBrightnessBlue,  0.0f, dayDirCap);

	// Enforce genuine dark midnight lighting & crisp twilight warmth regardless of atmosphere preset
	if (duskFactor > 0.01f && nightFactor < 0.85f) {
		float dObjCap = dayObjCap * (1.0f - 0.35f * duskFactor);
		float dDirCap = dayDirCap * (1.0f - 0.30f * duskFactor);
		c.m_fAmbientRed_Obj   = ClampFloat(c.m_fAmbientRed_Obj   * (1.0f - 0.18f * duskFactor), 0.0f, dObjCap);
		c.m_fAmbientGreen_Obj = ClampFloat(c.m_fAmbientGreen_Obj * (1.0f - 0.22f * duskFactor), 0.0f, dObjCap);
		c.m_fAmbientBlue_Obj  = ClampFloat(c.m_fAmbientBlue_Obj  * (1.0f - 0.16f * duskFactor), 0.0f, dObjCap);
		c.m_fAmbientBeforeBrightnessRed   = ClampFloat(c.m_fAmbientBeforeBrightnessRed   * (1.0f + 0.08f * duskFactor), 0.0f, dDirCap);
		c.m_fAmbientBeforeBrightnessGreen = ClampFloat(c.m_fAmbientBeforeBrightnessGreen * (1.0f - 0.04f * duskFactor), 0.0f, dDirCap);
		c.m_fAmbientBeforeBrightnessBlue  = ClampFloat(c.m_fAmbientBeforeBrightnessBlue  * (1.0f - 0.16f * duskFactor), 0.0f, dDirCap);
		c.m_nSkyBottomRed   = ClampU16Color(c.m_nSkyBottomRed   * (1.0f - 0.25f * duskFactor) + 85.0f * (0.25f * duskFactor));
		c.m_nSkyBottomGreen = ClampU16Color(c.m_nSkyBottomGreen * (1.0f - 0.25f * duskFactor) + 52.0f * (0.25f * duskFactor));
		c.m_nSkyBottomBlue  = ClampU16Color(c.m_nSkyBottomBlue  * (1.0f - 0.25f * duskFactor) + 60.0f * (0.25f * duskFactor));
	}
	if (nightFactor > 0.01f) {
		// Real dark urban night: lerp toward hard night ceilings so neither Vibrant/Cinema nor brightness=100%
		// can flood the map or blow out peds. Streetlamps & headlights provide localized warm pools!
		float nBri = 0.85f + 0.30f * briNorm;
		float ambTargetR = 10.0f * nBri, ambTargetG = 14.0f * nBri, ambTargetB = 24.0f * nBri;
		float objTargetR = 16.0f * nBri, objTargetG = 20.0f * nBri, objTargetB = 32.0f * nBri;
		float dirTargetR = 14.0f * nBri, dirTargetG = 18.0f * nBri, dirTargetB = 30.0f * nBri;
		float invN = 1.0f - nightFactor;
		c.m_fAmbientRed   = ClampFloat(c.m_fAmbientRed   * invN + ambTargetR * nightFactor, 0.0f, 255.0f);
		c.m_fAmbientGreen = ClampFloat(c.m_fAmbientGreen * invN + ambTargetG * nightFactor, 0.0f, 255.0f);
		c.m_fAmbientBlue  = ClampFloat(c.m_fAmbientBlue  * invN + ambTargetB * nightFactor, 0.0f, 255.0f);
		c.m_fAmbientRed_Obj   = ClampFloat(c.m_fAmbientRed_Obj   * invN + objTargetR * nightFactor, 0.0f, 255.0f);
		c.m_fAmbientGreen_Obj = ClampFloat(c.m_fAmbientGreen_Obj * invN + objTargetG * nightFactor, 0.0f, 255.0f);
		c.m_fAmbientBlue_Obj  = ClampFloat(c.m_fAmbientBlue_Obj  * invN + objTargetB * nightFactor, 0.0f, 255.0f);
		c.m_fAmbientBeforeBrightnessRed   = ClampFloat(c.m_fAmbientBeforeBrightnessRed   * invN + dirTargetR * nightFactor, 0.0f, 255.0f);
		c.m_fAmbientBeforeBrightnessGreen = ClampFloat(c.m_fAmbientBeforeBrightnessGreen * invN + dirTargetG * nightFactor, 0.0f, 255.0f);
		c.m_fAmbientBeforeBrightnessBlue  = ClampFloat(c.m_fAmbientBeforeBrightnessBlue  * invN + dirTargetB * nightFactor, 0.0f, 255.0f);
		c.m_nSkyTopRed    = ClampU16Color(c.m_nSkyTopRed    * invN + 1.0f  * nightFactor);
		c.m_nSkyTopGreen  = ClampU16Color(c.m_nSkyTopGreen  * invN + 3.0f  * nightFactor);
		c.m_nSkyTopBlue   = ClampU16Color(c.m_nSkyTopBlue   * invN + 9.0f  * nightFactor);
		c.m_nSkyBottomRed   = ClampU16Color(c.m_nSkyBottomRed   * invN + 5.0f  * nightFactor);
		c.m_nSkyBottomGreen = ClampU16Color(c.m_nSkyBottomGreen * invN + 9.0f  * nightFactor);
		c.m_nSkyBottomBlue  = ClampU16Color(c.m_nSkyBottomBlue  * invN + 20.0f * nightFactor);
		c.m_fIllumination = ClampFloat(c.m_fIllumination * invN + 0.28f * nightFactor, 0.20f, 1.8f);
		c.m_fSpriteBrightness = ClampFloat(c.m_fSpriteBrightness * invN + 1.10f * nightFactor, 0.2f, 1.8f);
		c.m_fLightsOnGroundBrightness = ClampFloat(c.m_fLightsOnGroundBrightness * invN + 1.65f * nightFactor, 0.2f, 2.4f);
		c.m_fPostFx1Alpha = ClampFloat(c.m_fPostFx1Alpha * (1.0f - 0.55f * nightFactor), 0.0f, 255.0f);
		c.m_fPostFx2Alpha = ClampFloat(c.m_fPostFx2Alpha * (1.0f - 0.55f * nightFactor), 0.0f, 255.0f);
	}
}

static bool g_bHasSavedPadControls = false;
static uint16_t g_savedDisablePlayerControls = 0;
static bool g_bHasSavedMapRect = false;
static float g_savedMapRect[4] = {0.0f, 0.0f, 0.0f, 0.0f};

static bool g_bMapWaypointActive = false;
static float g_fMapWaypointX = 0.0f;
static float g_fMapWaypointY = 0.0f;
static int32_t g_iMapWaypointBlip = 0;

static std::atomic<bool> g_pendingMapTap{false};
static std::atomic<float> g_pendingMapTapX{0.0f};
static std::atomic<float> g_pendingMapTapY{0.0f};

static bool g_bMapTouchActive = false;
static bool g_bMapTouchMulti = false;
static bool g_bMapTouchMoved = false;
static float g_fMapTouchDownX = 0.0f;
static float g_fMapTouchDownY = 0.0f;
static int64_t g_iMapTouchDownMs = 0;

static int64_t NowMonotonicMs() {
	struct timespec ts{};
	clock_gettime(CLOCK_MONOTONIC, &ts);
	return static_cast<int64_t>(ts.tv_sec) * 1000LL + static_cast<int64_t>(ts.tv_nsec / 1000000LL);
}

static void ResetMobileMenuMapFlags() {
#if !VER_x32
	if (!g_libGTASA) return;
	uintptr_t gMobileMenu = g_libGTASA + 0x8BE780;
	*reinterpret_cast<uint8_t*>(gMobileMenu + 0x8C) = 0; // m_bDrawMenuMap
	*reinterpret_cast<uint8_t*>(gMobileMenu + 0x8D) = 0; // m_bDrawingMap
#endif
}

static void UnloadMapAssetsOnly() {
#if !VER_x32
	if (!g_libGTASA || !g_bMapAssetsLoaded) return;
	uintptr_t gMobileMenu = g_libGTASA + 0x8BE780;
	void* menuDb = CHook::CallFunction<void*>("_ZN22TextureDatabaseRuntime11GetDatabaseEPKc", "menu");
	if (menuDb) {
		CHook::CallFunction<void>("_ZN22TextureDatabaseRuntime10UnregisterEPS_", menuDb);
	}
	for (int off = 0x38; off <= 0x60; off += 8) {
		uintptr_t tex = *reinterpret_cast<uintptr_t*>(gMobileMenu + off);
		if (tex) {
			CHook::CallFunction<void>("_Z16RwTextureDestroyP9RwTexture", tex);
			*reinterpret_cast<uintptr_t*>(gMobileMenu + off) = 0;
		}
	}
	// Do NOT call TextureDatabaseRuntime::UpdateStreaming(1.0f, true) here!
	// Passing force=true sweeps & evicts textures from EVERY database (world, HUD, radar)
	// down to the tiny 45 MB limit, causing the minimap and world to vanish on return.
	g_bMapAssetsLoaded = false;
#endif
}

static void SaveAndLockPadControls() {
#if !VER_x32
	if (!g_libGTASA) return;
	uintptr_t pad0 = CHook::CallFunction<uintptr_t>("_ZN4CPad6GetPadEi", 0);
	if (!pad0) return;
	if (!g_bHasSavedPadControls) {
		g_savedDisablePlayerControls = *reinterpret_cast<uint16_t*>(pad0 + 0x110);
		g_bHasSavedPadControls = true;
	}
	*reinterpret_cast<uint16_t*>(pad0 + 0x110) = 1;
	CHook::CallFunction<void>("_ZN4CPad5ClearEbb", pad0, false, true);
	CHook::CallFunction<void>("_ZN4CPad20ClearKeyBoardHistoryEv", pad0);
	CHook::CallFunction<void>("_ZN4CPad17ClearMouseHistoryEv", pad0);
#endif
}

static void RestorePadControls() {
#if !VER_x32
	if (!g_libGTASA) return;
	uintptr_t pad0 = CHook::CallFunction<uintptr_t>("_ZN4CPad6GetPadEi", 0);
	uintptr_t pad1 = CHook::CallFunction<uintptr_t>("_ZN4CPad6GetPadEi", 1);
	if (pad0) {
		CHook::CallFunction<void>("_ZN4CPad5ClearEbb", pad0, false, true);
		CHook::CallFunction<void>("_ZN4CPad20ClearKeyBoardHistoryEv", pad0);
		CHook::CallFunction<void>("_ZN4CPad17ClearMouseHistoryEv", pad0);
		*reinterpret_cast<uint8_t*>(pad0 + 0x113) = 1;
		*reinterpret_cast<uint32_t*>(pad0 + 0x134) = 0;
		if (g_bHasSavedPadControls) {
			*reinterpret_cast<uint16_t*>(pad0 + 0x110) = g_savedDisablePlayerControls;
			g_bHasSavedPadControls = false;
		}
	}
	if (pad1) {
		*reinterpret_cast<uint32_t*>(pad1 + 0x134) = 0;
	}
	*reinterpret_cast<int32_t*>(g_libGTASA + 0x8BE710) = 1; // CHID::m_nDeadFrames
#endif
}

static bool GetMapScreenTransform(float& outScreenW, float& outScreenH, float& outMapLeft, float& outMapTop, float& outMapSize) {
#if !VER_x32
	if (!g_libGTASA || !RsGlobal || RsGlobal->maximumWidth <= 0 || RsGlobal->maximumHeight <= 0) return false;
	uintptr_t gMobileMenu = g_libGTASA + 0x8BE780;
	float zoom = *reinterpret_cast<float*>(gMobileMenu + 0x78);
	float centerX = *reinterpret_cast<float*>(gMobileMenu + 0x7C);
	float centerY = *reinterpret_cast<float*>(gMobileMenu + 0x80);
	if (zoom < 1.0f || zoom > 5000.0f) return false;

	outScreenW = static_cast<float>(RsGlobal->maximumWidth);
	outScreenH = static_cast<float>(RsGlobal->maximumHeight);
	float scale = outScreenH / 448.0f;
	outMapLeft = (centerX - zoom) * scale;
	outMapTop = (centerY - zoom) * scale;
	outMapSize = (2.0f * zoom) * scale;
	return outMapSize > 1.0f;
#else
	(void)outScreenW; (void)outScreenH; (void)outMapLeft; (void)outMapTop; (void)outMapSize;
	return false;
#endif
}

static void SetIm2DVert(RwIm2DVertex& v, float x, float y, uint8_t r, uint8_t g, uint8_t b, uint8_t a) {
	RwIm2DVertexSetScreenX(&v, x);
	RwIm2DVertexSetScreenY(&v, y);
	RwIm2DVertexSetScreenZ(&v, 0.0f);
	RwIm2DVertexSetRecipCameraZ(&v, 1.0f);
	RwIm2DVertexSetIntRGBA(&v, r, g, b, a);
	RwIm2DVertexSetU(&v, 0.0f, 1.0f);
	RwIm2DVertexSetV(&v, 0.0f, 1.0f);
}

static void DrawSolidDisc2D(float cx, float cy, float radius, uint8_t r, uint8_t g, uint8_t b, uint8_t a, int segs = 16) {
	RwIm2DVertex verts[64];
	if (segs > 16) segs = 16;
	int idx = 0;
	const float twoPi = 6.2831853f;
	for (int i = 0; i < segs; i++) {
		float a0 = (twoPi * i) / segs;
		float a1 = (twoPi * (i + 1)) / segs;
		SetIm2DVert(verts[idx++], cx, cy, r, g, b, a);
		SetIm2DVert(verts[idx++], cx + cosf(a0) * radius, cy + sinf(a0) * radius, r, g, b, a);
		SetIm2DVert(verts[idx++], cx + cosf(a1) * radius, cy + sinf(a1) * radius, r, g, b, a);
	}
	RwIm2DRenderPrimitive(rwPRIMTYPETRILIST, verts, idx);
}

static void DrawCustomMapWaypointPin(float sx, float sy, float sz) {
	// Outer soft pulse ring
	float pulse = 0.5f + 0.5f * sinf(static_cast<float>(NowMonotonicMs()) * 0.0055f);
	DrawSolidDisc2D(sx, sy, sz * (0.45f + 0.42f * pulse), 255, 77, 94, static_cast<uint8_t>(95.0f * (1.0f - pulse * 0.55f)), 16);

	// Exact ground contact dot
	DrawSolidDisc2D(sx, sy, sz * 0.24f, 10, 14, 20, 210, 12);
	DrawSolidDisc2D(sx, sy, sz * 0.14f, 255, 77, 94, 255, 12);

	// Pin body (diamond-teardrop anchored at exact tip (sx, sy))
	float headY = sy - sz * 1.15f;
	float headR = sz * 0.58f;
	// Dark outline stem triangle
	RwIm2DVertex stemOut[3];
	SetIm2DVert(stemOut[0], sx, sy + sz * 0.08f, 10, 14, 20, 235);
	SetIm2DVert(stemOut[1], sx - headR * 0.85f, headY + headR * 0.15f, 10, 14, 20, 235);
	SetIm2DVert(stemOut[2], sx + headR * 0.85f, headY + headR * 0.15f, 10, 14, 20, 235);
	RwIm2DRenderPrimitive(rwPRIMTYPETRILIST, stemOut, 3);
	DrawSolidDisc2D(sx, headY, headR * 1.18f, 10, 14, 20, 235, 16);

	// Vibrant coral-red pin fill
	RwIm2DVertex stemIn[3];
	SetIm2DVert(stemIn[0], sx, sy - sz * 0.08f, 255, 77, 94, 255);
	SetIm2DVert(stemIn[1], sx - headR * 0.68f, headY + headR * 0.10f, 255, 77, 94, 255);
	SetIm2DVert(stemIn[2], sx + headR * 0.68f, headY + headR * 0.10f, 255, 77, 94, 255);
	RwIm2DRenderPrimitive(rwPRIMTYPETRILIST, stemIn, 3);
	DrawSolidDisc2D(sx, headY, headR, 255, 77, 94, 255, 16);

	// Crisp white center hole
	DrawSolidDisc2D(sx, headY, headR * 0.42f, 255, 255, 255, 255, 12);
}

static void DrawCustomMapPlayerChevron(float sx, float sy, float headingRad, float sz) {
	// GTA heading: 0 = North (+Y -> -screenY), +pi/2 = West (-X -> -screenX)
	float dirX = -sinf(headingRad);
	float dirY = -cosf(headingRad);
	float perpX = cosf(headingRad);
	float perpY = -sinf(headingRad);

	auto makeTriPair = [&](float scaleMul, float offY, uint8_t r, uint8_t g, uint8_t b, uint8_t a) {
		float s = sz * scaleMul;
		float cx = sx, cy = sy + offY;
		float tipX = cx + dirX * s * 1.18f, tipY = cy + dirY * s * 1.18f;
		float lftX = cx - dirX * s * 0.72f - perpX * s * 0.78f, lftY = cy - dirY * s * 0.72f - perpY * s * 0.78f;
		float rgtX = cx - dirX * s * 0.72f + perpX * s * 0.78f, rgtY = cy - dirY * s * 0.72f + perpY * s * 0.78f;
		float nchX = cx - dirX * s * 0.30f, nchY = cy - dirY * s * 0.30f;

		RwIm2DVertex v[6];
		SetIm2DVert(v[0], tipX, tipY, r, g, b, a);
		SetIm2DVert(v[1], lftX, lftY, r, g, b, a);
		SetIm2DVert(v[2], nchX, nchY, r, g, b, a);
		SetIm2DVert(v[3], tipX, tipY, r, g, b, a);
		SetIm2DVert(v[4], nchX, nchY, r, g, b, a);
		SetIm2DVert(v[5], rgtX, rgtY, r, g, b, a);
		RwIm2DRenderPrimitive(rwPRIMTYPETRILIST, v, 6);
	};

	// Subtle halo for visibility over dark roads and water
	DrawSolidDisc2D(sx, sy, sz * 1.05f, 16, 185, 129, 48, 16);
	// Soft drop shadow + dark crisp border
	makeTriPair(1.26f, sz * 0.09f, 6, 10, 16, 185);
	makeTriPair(1.20f, 0.0f, 10, 14, 20, 245);
	// Bright emerald directional arrow with crisp white inner highlight
	makeTriPair(0.95f, 0.0f, 16, 185, 129, 255);
	makeTriPair(0.54f, 0.0f, 243, 246, 250, 255);
}

void TrackCustomMapTouch(int type, int num, int posX, int posY) {
	if (!g_bCustomMapOpen.load()) {
		g_bMapTouchActive = false;
		g_bMapTouchMulti = false;
		g_bMapTouchMoved = false;
		return;
	}
	float fx = static_cast<float>(posX);
	float fy = static_cast<float>(posY);
	if (num != 0) {
		if (type == 2) g_bMapTouchMulti = true;
		return;
	}
	if (type == 2) { // push
		g_bMapTouchActive = true;
		g_bMapTouchMulti = false;
		g_bMapTouchMoved = false;
		g_fMapTouchDownX = fx;
		g_fMapTouchDownY = fy;
		g_iMapTouchDownMs = NowMonotonicMs();
	} else if (type == 3 && g_bMapTouchActive) { // move
		float h = (RsGlobal && RsGlobal->maximumHeight > 0) ? static_cast<float>(RsGlobal->maximumHeight) : 720.0f;
		float slop = ClampFloat(h * 0.036f, 22.0f, 44.0f);
		float dx = fx - g_fMapTouchDownX;
		float dy = fy - g_fMapTouchDownY;
		if ((dx * dx + dy * dy) > (slop * slop)) {
			g_bMapTouchMoved = true;
		}
	} else if (type == 1 && g_bMapTouchActive) { // pop
		int64_t elapsed = NowMonotonicMs() - g_iMapTouchDownMs;
		if (!g_bMapTouchMulti && !g_bMapTouchMoved && elapsed >= 0 && elapsed <= 450) {
			g_pendingMapTapX.store(fx);
			g_pendingMapTapY.store(fy);
			g_pendingMapTap.store(true);
		}
		g_bMapTouchActive = false;
		g_bMapTouchMulti = false;
		g_bMapTouchMoved = false;
	}
}

static void ClearCustomMapWaypoint() {
#if !VER_x32
	if (g_iMapWaypointBlip > 0) {
		CHook::CallFunction<void>("_ZN6CRadar9ClearBlipEi", g_iMapWaypointBlip);
		if (g_libGTASA) {
			*reinterpret_cast<int32_t*>(g_libGTASA + 0x8BE780 + 0x68) = 0;
		}
		g_iMapWaypointBlip = 0;
	}
#endif
	g_bMapWaypointActive = false;
}

static void ProcessPendingMapTap() {
	if (!g_pendingMapTap.exchange(false)) return;
	if (!g_bCustomMapOpen.load()) return;

	float sw = 0, sh = 0, mapL = 0, mapT = 0, mapSz = 0;
	if (!GetMapScreenTransform(sw, sh, mapL, mapT, mapSz)) return;

	float px = g_pendingMapTapX.load();
	float py = g_pendingMapTapY.load();

	// Toggle off if tapped close to current waypoint
	if (g_bMapWaypointActive) {
		float wpx = mapL + ((g_fMapWaypointX + 3000.0f) / 6000.0f) * mapSz;
		float wpy = mapT + ((3000.0f - g_fMapWaypointY) / 6000.0f) * mapSz;
		float hitR = ClampFloat(sh * 0.048f, 30.0f, 56.0f);
		float dx = px - wpx, dy = py - wpy;
		if ((dx * dx + dy * dy) <= (hitR * hitR)) {
			ClearCustomMapWaypoint();
			return;
		}
	}

	float wx = ClampFloat(((px - mapL) / mapSz) * 6000.0f - 3000.0f, -2999.0f, 2999.0f);
	float wy = ClampFloat(3000.0f - ((py - mapT) / mapSz) * 6000.0f, -2999.0f, 2999.0f);

	ClearCustomMapWaypoint();
	g_fMapWaypointX = wx;
	g_fMapWaypointY = wy;
	g_bMapWaypointActive = true;

#if !VER_x32
	if (g_libGTASA) {
		typedef int (*SetCoordBlipFn)(int, float, float, float, int, int, char*);
		auto fn = reinterpret_cast<SetCoordBlipFn>(g_libGTASA + 0x527A04);
		// Trigger hooked version via symbol so RPC_MapMarker fires when connected
		int blip = CHook::CallFunction<int>("_ZN6CRadar12SetCoordBlipE9eBlipType7CVectorj12eBlipDisplayPc",
			4, wx, wy, 0.0f, 0, 2, const_cast<char*>("CODEWAY"));
		(void)fn;
		if (blip > 0) {
			g_iMapWaypointBlip = blip;
			*reinterpret_cast<int32_t*>(g_libGTASA + 0x8BE780 + 0x68) = blip;
			CHook::CallFunction<void>("_ZN6CRadar13SetBlipSpriteEii", blip, 41);
		}
	}
#endif
}

static void DrawLine2D(float x0, float y0, float x1, float y1, float width, uint8_t r, uint8_t g, uint8_t b, uint8_t a) {
	float dx = x1 - x0;
	float dy = y1 - y0;
	float len = sqrtf(dx * dx + dy * dy);
	if (len < 0.5f) return;
	float nx = (-dy / len) * (width * 0.5f);
	float ny = (dx / len) * (width * 0.5f);
	RwIm2DVertex v[6];
	SetIm2DVert(v[0], x0 + nx, y0 + ny, r, g, b, a);
	SetIm2DVert(v[1], x0 - nx, y0 - ny, r, g, b, a);
	SetIm2DVert(v[2], x1 - nx, y1 - ny, r, g, b, a);
	SetIm2DVert(v[3], x0 + nx, y0 + ny, r, g, b, a);
	SetIm2DVert(v[4], x1 - nx, y1 - ny, r, g, b, a);
	SetIm2DVert(v[5], x1 + nx, y1 + ny, r, g, b, a);
	RwIm2DRenderPrimitive(rwPRIMTYPETRILIST, v, 6);
}

static void DrawDashedRoute2D(float x0, float y0, float x1, float y1, float width,
                              uint8_t r, uint8_t g, uint8_t b, float dashLen, float gapLen, bool drawChevrons) {
	float dx = x1 - x0;
	float dy = y1 - y0;
	float len = sqrtf(dx * dx + dy * dy);
	if (len < 4.0f) return;
	float ux = dx / len;
	float uy = dy / len;
	float px = -uy;
	float py = ux;

	// Subtle continuous dark outer casing so route stays legible over bright roads/buildings
	DrawLine2D(x0, y0, x1, y1, width + 3.0f, 8, 16, 20, 175);

	float step = dashLen + gapLen;
	float phase = fmodf(static_cast<float>(NowMonotonicMs()) * 0.045f, step);
	float d = -phase;
	while (d < len) {
		float s0 = ClampFloat(d, 0.0f, len);
		float s1 = ClampFloat(d + dashLen, 0.0f, len);
		if (s1 - s0 > 1.0f) {
			DrawLine2D(x0 + ux * s0, y0 + uy * s0, x0 + ux * s1, y0 + uy * s1, width, r, g, b, 240);
		}
		d += step;
	}

	if (drawChevrons && len > 42.0f) {
		float cStep = 52.0f;
		float cPhase = fmodf(static_cast<float>(NowMonotonicMs()) * 0.055f, cStep);
		float cLen = width * 1.35f;
		for (float s = cPhase + 18.0f; s < len - 18.0f; s += cStep) {
			float cx = x0 + ux * s;
			float cy = y0 + uy * s;
			float tipX = cx + ux * cLen, tipY = cy + uy * cLen;
			float lX = cx - ux * cLen * 0.45f - px * cLen * 0.95f;
			float lY = cy - uy * cLen * 0.45f - py * cLen * 0.95f;
			float rX = cx - ux * cLen * 0.45f + px * cLen * 0.95f;
			float rY = cy - uy * cLen * 0.45f + py * cLen * 0.95f;
			DrawLine2D(lX, lY, tipX, tipY, 2.2f, 240, 255, 248, 220);
			DrawLine2D(rX, rY, tipX, tipY, 2.2f, 240, 255, 248, 220);
		}
	}
}

static void DrawHouseIcon2D(float sx, float sy, float sz, uint8_t r, uint8_t g, uint8_t b) {
	// Dark outline
	float rw = sz * 0.95f;
	float bh = sz * 0.62f;
	RwIm2DVertex outRoof[3];
	SetIm2DVert(outRoof[0], sx, sy - sz * 0.98f, 10, 14, 18, 235);
	SetIm2DVert(outRoof[1], sx - rw - 2.0f, sy - sz * 0.05f, 10, 14, 18, 235);
	SetIm2DVert(outRoof[2], sx + rw + 2.0f, sy - sz * 0.05f, 10, 14, 18, 235);
	RwIm2DRenderPrimitive(rwPRIMTYPETRILIST, outRoof, 3);
	DrawLine2D(sx - rw * 0.68f, sy + bh * 0.42f, sx + rw * 0.68f, sy + bh * 0.42f, bh + 3.0f, 10, 14, 18, 235);

	// Colored fill
	RwIm2DVertex roof[3];
	SetIm2DVert(roof[0], sx, sy - sz * 0.80f, r, g, b, 255);
	SetIm2DVert(roof[1], sx - rw * 0.90f, sy - sz * 0.08f, r, g, b, 255);
	SetIm2DVert(roof[2], sx + rw * 0.90f, sy - sz * 0.08f, r, g, b, 255);
	RwIm2DRenderPrimitive(rwPRIMTYPETRILIST, roof, 3);
	DrawLine2D(sx - rw * 0.56f, sy + bh * 0.36f, sx + rw * 0.56f, sy + bh * 0.36f, bh, r, g, b, 255);
	// Door cutout
	DrawLine2D(sx, sy + bh * 0.12f, sx, sy + bh * 0.86f, sz * 0.36f, 18, 26, 30, 230);
}

static void DrawDiamond2D(float cx, float cy, float r, uint8_t cr, uint8_t cg, uint8_t cb, uint8_t ca) {
	RwIm2DVertex v[6];
	SetIm2DVert(v[0], cx, cy - r, cr, cg, cb, ca);
	SetIm2DVert(v[1], cx - r, cy, cr, cg, cb, ca);
	SetIm2DVert(v[2], cx, cy + r, cr, cg, cb, ca);
	SetIm2DVert(v[3], cx, cy - r, cr, cg, cb, ca);
	SetIm2DVert(v[4], cx, cy + r, cr, cg, cb, ca);
	SetIm2DVert(v[5], cx + r, cy, cr, cg, cb, ca);
	RwIm2DRenderPrimitive(rwPRIMTYPETRILIST, v, 6);
}

static void DrawMapIconShape(float sx, float sy, float sz, uint8_t sprite, uint32_t dwColor) {
	if (sprite == 31) { // Free house (green)
		DrawHouseIcon2D(sx, sy, sz, 34, 212, 113);
		return;
	}
	if (sprite == 32) { // Owned house (red)
		DrawHouseIcon2D(sx, sy, sz, 255, 82, 92);
		return;
	}
	if (sprite == 52 || sprite == 36 || sprite == 37 || sprite == 38) { // Bank / Business
		DrawSolidDisc2D(sx, sy, sz * 0.78f, 10, 14, 18, 235, 12);
		DrawSolidDisc2D(sx, sy, sz * 0.62f, 255, 209, 92, 255, 12);
		DrawSolidDisc2D(sx, sy, sz * 0.25f, 30, 24, 10, 235, 10);
		return;
	}
	if (sprite == 22) { // Hospital
		DrawSolidDisc2D(sx, sy, sz * 0.78f, 10, 14, 18, 235, 12);
		DrawSolidDisc2D(sx, sy, sz * 0.64f, 245, 248, 252, 255, 12);
		DrawLine2D(sx - sz * 0.36f, sy, sx + sz * 0.36f, sy, sz * 0.26f, 255, 59, 77, 255);
		DrawLine2D(sx, sy - sz * 0.36f, sx, sy + sz * 0.36f, sz * 0.26f, 255, 59, 77, 255);
		return;
	}
	if (sprite == 30) { // Police
		DrawDiamond2D(sx, sy, sz * 0.88f, 10, 14, 18, 235);
		DrawDiamond2D(sx, sy, sz * 0.68f, 56, 189, 248, 255);
		return;
	}
	if (sprite == 27 || sprite == 48 || sprite == 51 || sprite == 55) { // Tuning / Gas / Auto
		DrawDiamond2D(sx, sy, sz * 0.82f, 10, 14, 18, 235);
		DrawDiamond2D(sx, sy, sz * 0.62f, 251, 191, 36, 255);
		return;
	}
	if (sprite == 19 || sprite == 53 || sprite == 56) { // Flag / Race / Special
		DrawSolidDisc2D(sx, sy, sz * 0.74f, 10, 14, 18, 235, 12);
		DrawSolidDisc2D(sx, sy, sz * 0.56f, 255, 122, 69, 255, 12);
		return;
	}
	// Fallback colored dot using dwColor (0xRRGGBBAA)
	uint8_t r = static_cast<uint8_t>((dwColor >> 24) & 0xFF);
	uint8_t g = static_cast<uint8_t>((dwColor >> 16) & 0xFF);
	uint8_t b = static_cast<uint8_t>((dwColor >> 8) & 0xFF);
	if (r < 25 && g < 25 && b < 25) { r = 232; g = 242; b = 245; }
	DrawSolidDisc2D(sx, sy, sz * 0.56f, 10, 14, 18, 225, 10);
	DrawSolidDisc2D(sx, sy, sz * 0.40f, r, g, b, 255, 10);
}

static bool GetActiveGpsTarget(float& outX, float& outY, int& outKind) {
	if (pGame && pGame->m_bRaceCheckpointsEnabled) {
		const CVector& rp = pGame->GetRaceCheckpointPos();
		outX = rp.x;
		outY = rp.y;
		outKind = 2;
		return true;
	}
	if (pGame && pGame->m_bCheckpointsEnabled) {
		const CVector& cp = pGame->GetCheckpointPos();
		outX = cp.x;
		outY = cp.y;
		outKind = 1;
		return true;
	}
	if (g_bMapWaypointActive) {
		outX = g_fMapWaypointX;
		outY = g_fMapWaypointY;
		outKind = 3;
		return true;
	}
	outKind = 0;
	return false;
}

static void ProcessPendingMapControls() {
#if !VER_x32
	if (g_libGTASA) {
		uintptr_t gMobileMenu = g_libGTASA + 0x8BE780;
		int zoomDelta = g_pendingMapZoom.exchange(0);
		if (zoomDelta != 0 && RsGlobal && RsGlobal->maximumHeight > 0) {
			float sw = static_cast<float>(RsGlobal->maximumWidth);
			float sh = static_cast<float>(RsGlobal->maximumHeight);
			float scale = sh / 448.0f;
			float oldZ = *reinterpret_cast<float*>(gMobileMenu + 0x78);
			float oldCx = *reinterpret_cast<float*>(gMobileMenu + 0x7C);
			float oldCy = *reinterpret_cast<float*>(gMobileMenu + 0x80);
			if (oldZ >= 1.0f && oldZ <= 5000.0f) {
				float midX = (sw * 0.5f) / scale;
				float midY = (sh * 0.5f) / scale;
				float u = (midX - (oldCx - oldZ)) / (2.0f * oldZ);
				float v = (midY - (oldCy - oldZ)) / (2.0f * oldZ);
				float newZ = ClampFloat(oldZ * (zoomDelta > 0 ? 1.35f : 0.74f), 140.0f, 1200.0f);
				*reinterpret_cast<float*>(gMobileMenu + 0x78) = newZ;
				*reinterpret_cast<float*>(gMobileMenu + 0x7C) = midX - (u * 2.0f - 1.0f) * newZ;
				*reinterpret_cast<float*>(gMobileMenu + 0x80) = midY - (v * 2.0f - 1.0f) * newZ;
			}
		}
		if (g_pendingMapRecenter.exchange(false) && pGame) {
			CPlayerPed* pPed = pGame->FindPlayerPed();
			if (pPed && pPed->m_pPed && RsGlobal && RsGlobal->maximumHeight > 0) {
				CVector pos = pPed->m_pPed->GetPosition();
				float sw = static_cast<float>(RsGlobal->maximumWidth);
				float sh = static_cast<float>(RsGlobal->maximumHeight);
				float scale = sh / 448.0f;
				float z = *reinterpret_cast<float*>(gMobileMenu + 0x78);
				float u = (pos.x + 3000.0f) / 6000.0f;
				float v = (3000.0f - pos.y) / 6000.0f;
				*reinterpret_cast<float*>(gMobileMenu + 0x7C) = (sw * 0.5f) / scale - (u * 2.0f - 1.0f) * z;
				*reinterpret_cast<float*>(gMobileMenu + 0x80) = (sh * 0.5f) / scale - (v * 2.0f - 1.0f) * z;
			}
		}
	}
#endif
	if (g_pendingMapClearWp.exchange(false)) {
		ClearCustomMapWaypoint();
	}
}

static void DrawCheckpointBeacon2D(float sx, float sy, float sz, uint8_t r, uint8_t g, uint8_t b) {
	float pulse = 0.5f + 0.5f * sinf(static_cast<float>(NowMonotonicMs()) * 0.0065f);
	DrawSolidDisc2D(sx, sy, sz * (0.95f + 0.65f * pulse), r, g, b, static_cast<uint8_t>(110.0f * (1.0f - pulse * 0.6f)), 16);
	DrawSolidDisc2D(sx, sy, sz * 0.72f, 10, 14, 18, 240, 14);
	DrawSolidDisc2D(sx, sy, sz * 0.56f, r, g, b, 255, 14);
	DrawSolidDisc2D(sx, sy, sz * 0.24f, 255, 255, 255, 255, 10);
}

void DrawCustomMapOverlay() {
	ProcessPendingMapControls();
	ProcessPendingMapTap();
	if (!g_bCustomMapOpen.load()) return;

	float sw = 0, sh = 0, mapL = 0, mapT = 0, mapSz = 0;
	if (!GetMapScreenTransform(sw, sh, mapL, mapT, mapSz)) return;

	auto w2s = [&](float wx, float wy, float& sx, float& sy) {
		sx = mapL + ((wx + 3000.0f) / 6000.0f) * mapSz;
		sy = mapT + ((3000.0f - wy) / 6000.0f) * mapSz;
	};

	float markerSz = ClampFloat(sh * 0.021f, 13.0f, 30.0f);
	float iconSz = ClampFloat(sh * 0.015f, 8.5f, 16.0f);
	bool showHouses = g_bShowHouseIcons.load();

	RwRenderStateSet(rwRENDERSTATEZTESTENABLE, RWRSTATE(FALSE));
	RwRenderStateSet(rwRENDERSTATEZWRITEENABLE, RWRSTATE(FALSE));
	RwRenderStateSet(rwRENDERSTATEVERTEXALPHAENABLE, RWRSTATE(TRUE));
	RwRenderStateSet(rwRENDERSTATESRCBLEND, RWRSTATE(rwBLENDSRCALPHA));
	RwRenderStateSet(rwRENDERSTATEDESTBLEND, RWRSTATE(rwBLENDINVSRCALPHA));
	RwRenderStateSet(rwRENDERSTATECULLMODE, RWRSTATE(rwCULLMODECULLNONE));
	RwRenderStateSet(rwRENDERSTATETEXTURERASTER, RWRSTATE(NULL));

	// 1. Local player position + active GPS route line (synced with minimap!)
	float px = 0.0f, py = 0.0f;
	bool hasPlayer = false;
	if (pGame) {
		CPlayerPed* pPed = pGame->FindPlayerPed();
		if (pPed && pPed->m_pPed) {
			CVector pos = pPed->m_pPed->GetPosition();
			px = pos.x; py = pos.y;
			hasPlayer = true;
		}
	}

	float tx = 0.0f, ty = 0.0f;
	int targetKind = 0;
	bool hasTarget = GetActiveGpsTarget(tx, ty, targetKind);
	// No fake straight line cutting across buildings/water!
	// If race checkpoint has a next leg, show a very subtle dotted indicator between consecutive race checkpoints only.
	if (hasTarget && targetKind == 2 && pGame) {
		const CVector& np = pGame->GetRaceCheckpointNextPos();
		if (fabsf(np.x) > 1.0f || fabsf(np.y) > 1.0f) {
			float sx1, sy1, sx2, sy2;
			w2s(tx, ty, sx1, sy1);
			w2s(np.x, np.y, sx2, sy2);
			DrawDashedRoute2D(sx1, sy1, sx2, sy2, ClampFloat(sh * 0.0032f, 2.0f, 3.0f),
			                  251, 191, 36, 8.0f, 12.0f, false);
		}
	}

	// Push live distance & status to clean map pill (throttled ~5Hz or on change)
	if (pJavaWrapper) {
		static int64_t s_lastStatusMs = 0;
		static int s_lastDist = -1, s_lastKind = -1;
		static bool s_lastWp = false;
		int64_t nowMs = NowMonotonicMs();
		int distM = (hasTarget && hasPlayer) ? static_cast<int>(hypotf(tx - px, ty - py) + 0.5f) : 0;
		if (nowMs - s_lastStatusMs > 180 || distM != s_lastDist || targetKind != s_lastKind || g_bMapWaypointActive != s_lastWp) {
			s_lastStatusMs = nowMs;
			s_lastDist = distM;
			s_lastKind = targetKind;
			s_lastWp = g_bMapWaypointActive;
			pJavaWrapper->UpdateMapStatus(hasTarget, targetKind, distM, g_bMapWaypointActive);
		}
	}

	// 2. Draw all synced server MapIcons (houses, businesses, banks, jobs, police, hospitals, etc.)
	std::vector<std::pair<float, float>> drawnPts;
	drawnPts.reserve(128);
	if (pNetGame) {
		const auto* mapIcons = pNetGame->GetMapIcons();
		for (int i = 0; i < MAX_MAP_ICONS; i++) {
			const auto& ic = mapIcons[i];
			if (!ic.active) continue;
			if (!showHouses && (ic.type == 31 || ic.type == 32)) continue;
			float sx, sy;
			w2s(ic.x, ic.y, sx, sy);
			if (sx < -iconSz * 2 || sx > sw + iconSz * 2 || sy < -iconSz * 2 || sy > sh + iconSz * 2) continue;
			DrawMapIconShape(sx, sy, iconSz, ic.type, ic.color);
			drawnPts.emplace_back(ic.x, ic.y);
		}
	}

	// 3. Also scan native CRadar::ms_RadarTrace (250 slots, stride 0x30 — verified arm64 disassembly!)
#if !VER_x32
	if (g_libGTASA) {
		static uint8_t* s_pTraces = nullptr;
		static bool s_resolved = false;
		if (!s_resolved) {
			s_resolved = true;
			void* sym = dlsym(CHook::lib, "_ZN6CRadar13ms_RadarTraceE");
			s_pTraces = sym ? reinterpret_cast<uint8_t*>(sym) : reinterpret_cast<uint8_t*>(g_libGTASA + 0xC21728);
		}
		if (s_pTraces) {
			for (int i = 0; i < 250; i++) {
				uint8_t* t = s_pTraces + i * 0x30;
				uint16_t flags = *reinterpret_cast<uint16_t*>(t + 0x29);
				if ((flags & 0x0002) == 0) continue; // m_bInUse
				uint8_t display = (flags >> 8) & 0x3;
				if (display == 0 || display == 1) continue; // hidden or 3D-only
				uint8_t sprite = t[0x28];
				if (sprite == 41) continue; // waypoint drawn with custom pin below
				if (!showHouses && (sprite == 31 || sprite == 32)) continue;
				uint8_t blipType = (flags >> 10) & 0xF;
				if (blipType != 4 && blipType != 5) continue; // coord / contact blips only (players drawn separately)
				float bx = *reinterpret_cast<float*>(t + 0x08);
				float by = *reinterpret_cast<float*>(t + 0x0C);
				if (fabsf(bx) > 3500.0f || fabsf(by) > 3500.0f) continue;
				// Dedup against server MapIcons & active checkpoint
				bool dup = false;
				for (const auto& dp : drawnPts) {
					if (fabsf(dp.first - bx) < 3.0f && fabsf(dp.second - by) < 3.0f) { dup = true; break; }
				}
				if (dup) continue;
				if (hasTarget && fabsf(tx - bx) < 3.0f && fabsf(ty - by) < 3.0f) continue;
				float sx, sy;
				w2s(bx, by, sx, sy);
				if (sx < -iconSz * 2 || sx > sw + iconSz * 2 || sy < -iconSz * 2 || sy > sh + iconSz * 2) continue;
				uint32_t col = *reinterpret_cast<uint32_t*>(t + 0x00);
				DrawMapIconShape(sx, sy, iconSz * 0.92f, sprite, col);
			}
		}
	}
#endif

	// 4. Draw streamed remote players (color-coded dots)
	if (pNetGame && pNetGame->GetPlayerPool()) {
		CPlayerPool* pool = pNetGame->GetPlayerPool();
		PLAYERID localId = pool->GetLocalPlayerID();
		float pr = ClampFloat(sh * 0.0085f, 5.0f, 8.5f);
		for (PLAYERID pid = 0; pid < MAX_PLAYERS; pid++) {
			if (pid == localId || !pool->GetSlotState(pid)) continue;
			CRemotePlayer* rp = pool->GetAt(pid);
			if (!rp) continue;
			CPlayerPed* rped = rp->GetPlayerPed();
			if (!rped || !rped->m_pPed) continue;
			CVector rpos = rped->m_pPed->GetPosition();
			float sx, sy;
			w2s(rpos.x, rpos.y, sx, sy);
			if (sx < -16 || sx > sw + 16 || sy < -16 || sy > sh + 16) continue;
			uint32_t pcol = rp->GetPlayerColor();
			uint8_t rr = static_cast<uint8_t>((pcol >> 24) & 0xFF);
			uint8_t gg = static_cast<uint8_t>((pcol >> 16) & 0xFF);
			uint8_t bb = static_cast<uint8_t>((pcol >> 8) & 0xFF);
			if (rr < 25 && gg < 25 && bb < 25) { rr = 56; gg = 189; bb = 248; }
			DrawSolidDisc2D(sx, sy, pr + 1.8f, 8, 12, 16, 230, 12);
			DrawSolidDisc2D(sx, sy, pr, rr, gg, bb, 255, 12);
		}
	}

	// 5. Active server /gps checkpoint & race checkpoint beacons (fully synced!)
	if (pGame && pGame->m_bCheckpointsEnabled) {
		const CVector& cp = pGame->GetCheckpointPos();
		float sx, sy;
		w2s(cp.x, cp.y, sx, sy);
		DrawCheckpointBeacon2D(ClampFloat(sx, markerSz, sw - markerSz), ClampFloat(sy, markerSz, sh - markerSz),
		                       markerSz * 0.92f, 255, 77, 94);
	}
	if (pGame && pGame->m_bRaceCheckpointsEnabled) {
		const CVector& rp = pGame->GetRaceCheckpointPos();
		float sx, sy;
		w2s(rp.x, rp.y, sx, sy);
		DrawCheckpointBeacon2D(ClampFloat(sx, markerSz, sw - markerSz), ClampFloat(sy, markerSz, sh - markerSz),
		                       markerSz * 0.96f, 251, 191, 36);
	}

	// 6. User tap waypoint pin (synced to minimap via CRadar::SetCoordBlip sprite 41)
	if (g_bMapWaypointActive) {
		float wpx, wpy;
		w2s(g_fMapWaypointX, g_fMapWaypointY, wpx, wpy);
		if (wpx >= -markerSz * 2 && wpx <= sw + markerSz * 2 && wpy >= -markerSz * 2 && wpy <= sh + markerSz * 2) {
			DrawCustomMapWaypointPin(wpx, wpy, markerSz);
		}
	}

	// 7. Local player directional emerald arrow (always on top, constant screen size)
	if (hasPlayer) {
		float sx, sy;
		w2s(px, py, sx, sy);
		float heading = 0.0f;
#if !VER_x32
		heading = CHook::CallFunction<float>("_Z17FindPlayerHeadingi", 0);
#endif
		sx = ClampFloat(sx, markerSz, sw - markerSz);
		sy = ClampFloat(sy, markerSz, sh - markerSz);
		DrawCustomMapPlayerChevron(sx, sy, heading, markerSz);
	}
}

void DrawMinimapGpsOverlay() {
	if (!bGameInited || !pGame || g_bCustomMapOpen.load() || g_bCustomPauseOpen.load() || g_authOverlayOpen.load() || g_familyOverlayOpen.load() || g_econOverlayOpen.load() || g_adminOverlayMode.load() == 2) return;
#if !VER_x32
	if (!g_libGTASA) return;
	// Wait until map mode flag is strictly 0 so TransformRadarPointToScreenSpace returns direct screen pixels
	uintptr_t gMobileMenu = g_libGTASA + 0x8BE780;
	if (*reinterpret_cast<uint8_t*>(gMobileMenu + 0x8C) != 0) return;

	typedef void (*RadarToScreenFn)(CVector2D*, const CVector2D*);
	typedef void (*WorldToRadarFn)(CVector2D*, const CVector2D*);
	static RadarToScreenFn fnRadarToScreen = nullptr;
	static WorldToRadarFn fnWorldToRadar = nullptr;
	static bool s_inited = false;
	if (!s_inited) {
		s_inited = true;
		void* s1 = dlsym(CHook::lib, "_ZN6CRadar32TransformRadarPointToScreenSpaceER9CVector2DRKS0_");
		void* s2 = dlsym(CHook::lib, "_ZN6CRadar35TransformRealWorldPointToRadarSpaceER9CVector2DRKS0_");
		fnRadarToScreen = reinterpret_cast<RadarToScreenFn>(s1 ? s1 : reinterpret_cast<void*>(g_libGTASA + 0x524A30));
		fnWorldToRadar = reinterpret_cast<WorldToRadarFn>(s2 ? s2 : reinterpret_cast<void*>(g_libGTASA + 0x524AD0));
	}
	if (!fnRadarToScreen || !fnWorldToRadar) return;

	// Snap Android ПЛАНШЕТ bar right underneath the circular minimap
	CVector2D r0{0.0f, 0.0f}, rBot{0.0f, -1.0f}, rRgt{1.0f, 0.0f};
	CVector2D sCtr{}, sBot{}, sRgt{};
	fnRadarToScreen(&sCtr, &r0);
	fnRadarToScreen(&sBot, &rBot);
	fnRadarToScreen(&sRgt, &rRgt);
	float radPx = fabsf(sRgt.x - sCtr.x);
	if (pJavaWrapper && radPx > 20.0f && sCtr.x > 10.0f && sBot.y > 10.0f) {
		static int s_lastCx = -1, s_lastBy = -1;
		int cx = static_cast<int>(sCtr.x + 0.5f);
		int by = static_cast<int>(sBot.y + 0.5f);
		if (abs(cx - s_lastCx) > 2 || abs(by - s_lastBy) > 2) {
			s_lastCx = cx;
			s_lastBy = by;
			pJavaWrapper->PositionTabletBar(cx, by, static_cast<int>(radPx + 0.5f));
		}
	}

	// Draw clean directional rim pointer on minimap edge when active target is off-radar (no ugly line cutting through map)
	float tx = 0.0f, ty = 0.0f;
	int targetKind = 0;
	if (!GetActiveGpsTarget(tx, ty, targetKind)) return;
	CPlayerPed* pPed = pGame->FindPlayerPed();
	if (!pPed || !pPed->m_pPed) return;
	CVector pos = pPed->m_pPed->GetPosition();

	CVector2D wStart{pos.x, pos.y}, wEnd{tx, ty};
	CVector2D rs{}, re{};
	fnWorldToRadar(&rs, &wStart);
	fnWorldToRadar(&re, &wEnd);

	float dx = re.x - rs.x;
	float dy = re.y - rs.y;
	float distR = sqrtf(dx * dx + dy * dy);
	if (distR <= 0.90f) return; // Target is already inside the circular minimap

	float scale = 0.96f / distR;
	CVector2D edgeR{rs.x + dx * scale, rs.y + dy * scale};
	CVector2D p0{}, p1{};
	fnRadarToScreen(&p0, &rs);
	fnRadarToScreen(&p1, &edgeR);

	float sdx = p1.x - p0.x;
	float sdy = p1.y - p0.y;
	float slen = sqrtf(sdx * sdx + sdy * sdy);
	if (slen < 1.0f) return;
	float ux = sdx / slen, uy = sdy / slen;
	float pxn = -uy, pyn = ux;
	float arrowSz = ClampFloat(radPx * 0.14f, 7.0f, 13.0f);

	uint8_t cr = (targetKind == 2) ? 251 : (targetKind == 1 ? 255 : 34);
	uint8_t cg = (targetKind == 2) ? 191 : (targetKind == 1 ? 77  : 212);
	uint8_t cb = (targetKind == 2) ? 36  : (targetKind == 1 ? 94  : 113);

	RwRenderStateSet(rwRENDERSTATEZTESTENABLE, RWRSTATE(FALSE));
	RwRenderStateSet(rwRENDERSTATEZWRITEENABLE, RWRSTATE(FALSE));
	RwRenderStateSet(rwRENDERSTATEVERTEXALPHAENABLE, RWRSTATE(TRUE));
	RwRenderStateSet(rwRENDERSTATESRCBLEND, RWRSTATE(rwBLENDSRCALPHA));
	RwRenderStateSet(rwRENDERSTATEDESTBLEND, RWRSTATE(rwBLENDINVSRCALPHA));
	RwRenderStateSet(rwRENDERSTATECULLMODE, RWRSTATE(rwCULLMODECULLNONE));
	RwRenderStateSet(rwRENDERSTATETEXTURERASTER, RWRSTATE(NULL));

	// Dark outline triangle pointing outward toward the destination
	RwIm2DVertex vOut[3];
	SetIm2DVert(vOut[0], p1.x + ux * (arrowSz * 0.72f + 2.0f), p1.y + uy * (arrowSz * 0.72f + 2.0f), 8, 12, 16, 240);
	SetIm2DVert(vOut[1], p1.x - ux * (arrowSz * 0.55f + 1.5f) - pxn * (arrowSz * 0.72f + 2.0f), p1.y - uy * (arrowSz * 0.55f + 1.5f) - pyn * (arrowSz * 0.72f + 2.0f), 8, 12, 16, 240);
	SetIm2DVert(vOut[2], p1.x - ux * (arrowSz * 0.55f + 1.5f) + pxn * (arrowSz * 0.72f + 2.0f), p1.y - uy * (arrowSz * 0.55f + 1.5f) + pyn * (arrowSz * 0.72f + 2.0f), 8, 12, 16, 240);
	RwIm2DRenderPrimitive(rwPRIMTYPETRILIST, vOut, 3);

	// Crisp colored directional pointer fill
	RwIm2DVertex vIn[3];
	SetIm2DVert(vIn[0], p1.x + ux * (arrowSz * 0.72f), p1.y + uy * (arrowSz * 0.72f), cr, cg, cb, 255);
	SetIm2DVert(vIn[1], p1.x - ux * (arrowSz * 0.52f) - pxn * (arrowSz * 0.66f), p1.y - uy * (arrowSz * 0.52f) - pyn * (arrowSz * 0.66f), cr, cg, cb, 255);
	SetIm2DVert(vIn[2], p1.x - ux * (arrowSz * 0.52f) + pxn * (arrowSz * 0.66f), p1.y - uy * (arrowSz * 0.52f) + pyn * (arrowSz * 0.66f), cr, cg, cb, 255);
	RwIm2DRenderPrimitive(rwPRIMTYPETRILIST, vIn, 3);
#endif
}

void SetCustomMapOpen(bool open);

void OpenCleanMap() {
	if (!bGameInited || !pGame || pGame->bIsGameExiting) return;
	if (g_authOverlayOpen.load() || g_familyOverlayOpen.load() || g_econOverlayOpen.load() || g_adminOverlayMode.load() == 2) return;
	if (ShouldSuppressAutoMap()) return;
	if (g_bCustomMapOpen.load()) return;
	if (pJavaWrapper) {
		pJavaWrapper->ShowPauseMenu(false, "", 0);
		pJavaWrapper->ShowCleanMap(true);
	}
	SetCustomMapOpen(true);
}

void OpenCustomPauseMenu() {
	if (!bGameInited || !pGame || pGame->bIsGameExiting) return;
	if (g_authOverlayOpen.load() || g_familyOverlayOpen.load() || g_econOverlayOpen.load() || g_adminOverlayMode.load() == 2) return;
	if (g_bCustomPauseOpen.load()) return;
	g_bCustomPauseOpen.store(true);
	g_bCustomMapOpen.store(false);
	ResetMobileMenuMapFlags();
	SaveAndLockPadControls();
	// Keep game loop, network sync, and incoming damage LIVE while Tablet is open!
	// (Do NOT call CTimer::StartUserPause() — that froze player & flagged AFK 24/7.)
	if (pUI && pUI->chat()) pUI->chat()->setVisible(false);

	int playerId = 0;
	const char* nick = pSettings ? pSettings->Get().szNickName : "";
	if (pNetGame && pNetGame->GetPlayerPool()) {
		playerId = pNetGame->GetPlayerPool()->GetLocalPlayerID();
	}
	if (pJavaWrapper) {
		pJavaWrapper->ShowPauseMenu(true, nick, playerId);
	}
}

void SetCustomMapOpen(bool open) {
	if (!bGameInited || !pGame) return;
#if !VER_x32
	uintptr_t gMobileMenu = g_libGTASA + 0x8BE780;
	uintptr_t widgetsPtr = *reinterpret_cast<uintptr_t*>(g_libGTASA + 0x850910);
	uintptr_t widgetMap = widgetsPtr ? *reinterpret_cast<uintptr_t*>(widgetsPtr + 0x4B0) : 0;

	if (open && !g_bCustomMapOpen.load()) {
		if (!g_bCustomPauseOpen.load()) {
			g_bCustomPauseOpen.store(true);
			SaveAndLockPadControls();
			if (pUI && pUI->chat()) pUI->chat()->setVisible(false);
		}
		if (widgetMap && !g_bHasSavedMapRect) {
			memcpy(g_savedMapRect, reinterpret_cast<const void*>(widgetMap + 0x2C), sizeof(g_savedMapRect));
			g_bHasSavedMapRect = true;
		}
		// Keep default zoom sane before centering
		float curZoom = *reinterpret_cast<float*>(gMobileMenu + 0x78);
		if (curZoom < 120.0f || curZoom > 1400.0f) {
			*reinterpret_cast<float*>(gMobileMenu + 0x78) = 280.0f;
		}
		CHook::CallFunction<void>(g_libGTASA + 0x368994); // Menu_MapInitPause
		// Set flag BEFORE MobileMenu::Load so CTimer::StartUserPause() inside it is ignored.
		g_bCustomMapOpen.store(true);
		if (!g_bMapAssetsLoaded) {
			CHook::CallFunction<void>(g_libGTASA + 0x35729C, gMobileMenu); // MobileMenu::Load
			g_bMapAssetsLoaded = true;
		}
		g_bMapTouchActive = false;
		g_bMapTouchMulti = false;
		g_bMapTouchMoved = false;
		g_pendingMapTap.store(false);
	} else if (!open && g_bCustomMapOpen.load()) {
		g_bCustomMapOpen.store(false);
		g_pendingMapTap.store(false);
		g_bMapTouchActive = false;
		UnloadMapAssetsOnly();
		ResetMobileMenuMapFlags();
		if (widgetMap && g_bHasSavedMapRect) {
			memcpy(reinterpret_cast<void*>(widgetMap + 0x2C), g_savedMapRect, sizeof(g_savedMapRect));
			g_bHasSavedMapRect = false;
		}
	}
#else
	g_bCustomMapOpen.store(open);
#endif
}

void ResumeFromCustomPause() {
	if (g_bCustomMapOpen.load()) {
		SetCustomMapOpen(false);
	}
	ResetMobileMenuMapFlags();
	if (g_bCustomPauseOpen.load()) {
		g_bCustomPauseOpen.store(false);
		if (!g_familyOverlayOpen.load() && !g_econOverlayOpen.load() && g_adminOverlayMode.load() != 2) {
			RestorePadControls();
		}
	}
	// Guarantee game timer & UI are never stuck paused after closing Map/Tablet.
	CTimer::m_UserPause = false;
	if (pUI) {
		pUI->setVisible(true);
		if (pUI->chat() && !g_authOverlayOpen.load() && !g_familyOverlayOpen.load() && !g_econOverlayOpen.load() && g_adminOverlayMode.load() != 2) pUI->chat()->setVisible(true);
	}
	if (pJavaWrapper) {
		pJavaWrapper->ShowCleanMap(false);
		pJavaWrapper->ShowPauseMenu(false, "", 0);
		pJavaWrapper->SetPauseState(false);
	}
}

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
		pUI->buttonpanel()->setVisible(false);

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
			if (pJavaWrapper) {
				pJavaWrapper->UpdateLoadingScreen(100, "Готово");
				pJavaWrapper->HideLoadingScreen();
			}
		}

		if (pJavaWrapper) {
			pJavaWrapper->UpdateLoadingScreen(80, "Инициализация клиента");
			pJavaWrapper->SetHudVisible(true);
		}
		ApplyAllEngineSettings();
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
		if (pJavaWrapper) pJavaWrapper->UpdateLoadingScreen(86, "Подключение к серверу Москва");
		pNetGame = new CNetGame(szHost, iPort, pSettings->Get().szNickName, pSettings->Get().szPassword);
		bNetworkInited = true;

        FLog("DoInitStuff end");
	}
}

extern "C" {
	JNIEXPORT void JNICALL Java_com_samp_mobile_game_SAMP_initializeSAMP(JNIEnv *pEnv, jobject thiz)
	{
		if (pJavaWrapper)
		{
			delete pJavaWrapper;
			pJavaWrapper = nullptr;
		}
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
		g_pendingAimState.store(enabled == JNI_TRUE ? 1 : 0);
	}
	JNIEXPORT void JNICALL Java_com_samp_mobile_game_SAMP_nativeCycleWeapon(JNIEnv* pEnv, jobject thiz)
	{
		g_pendingCycleWeapon.store(true);
	}
	JNIEXPORT void JNICALL Java_com_samp_mobile_game_SAMP_nativeEnterPassenger(JNIEnv* pEnv, jobject thiz)
	{
		g_pendingEnterPassenger.store(true);
	}
	JNIEXPORT void JNICALL Java_com_samp_mobile_game_SAMP_nativeUploadSkyboxTex(JNIEnv* pEnv, jobject thiz, jint slot, jint width, jint height, jbyteArray rgbaArr)
	{
		if (!rgbaArr || width <= 0 || height <= 0) return;
		jsize len = pEnv->GetArrayLength(rgbaArr);
		jbyte* ptr = pEnv->GetByteArrayElements(rgbaArr, nullptr);
		if (ptr && len > 0) {
			GraphicsTweaks::QueueSkyboxImage(static_cast<int>(slot), static_cast<int>(width), static_cast<int>(height),
				reinterpret_cast<const uint8_t*>(ptr), static_cast<size_t>(len));
		}
		if (ptr) pEnv->ReleaseByteArrayElements(rgbaArr, ptr, JNI_ABORT);
	}
	JNIEXPORT void JNICALL Java_com_samp_mobile_game_SAMP_nativeUploadHudIcon(JNIEnv* pEnv, jobject thiz, jint slot, jint width, jint height, jbyteArray rgbaArr)
	{
		if (!rgbaArr || width <= 0 || height <= 0) return;
		jsize len = pEnv->GetArrayLength(rgbaArr);
		jbyte* ptr = pEnv->GetByteArrayElements(rgbaArr, nullptr);
		if (ptr && len > 0) {
			WidgetIcons::QueueIcon(static_cast<int>(slot), static_cast<int>(width), static_cast<int>(height),
				reinterpret_cast<const uint8_t*>(ptr), static_cast<size_t>(len));
		}
		if (ptr) pEnv->ReleaseByteArrayElements(rgbaArr, ptr, JNI_ABORT);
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
	JNIEXPORT void JNICALL Java_com_samp_mobile_game_SAMP_nativeTriggerPadKey(JNIEnv* pEnv, jobject thiz, jint keyId)
	{
		if (keyId >= 0 && keyId < (ePadKeys::SIZE + 4)) {
			g_pendingPadKey.store(static_cast<int>(keyId));
		}
	}
	JNIEXPORT void JNICALL Java_com_samp_mobile_game_SAMP_nativeOpenPause(JNIEnv* pEnv, jobject thiz)
	{
		g_pendingPauseAction.store(1);
	}
	JNIEXPORT void JNICALL Java_com_samp_mobile_game_SAMP_nativeResumeGame(JNIEnv* pEnv, jobject thiz)
	{
		g_pendingPauseAction.store(2);
	}
	JNIEXPORT void JNICALL Java_com_samp_mobile_game_SAMP_nativeSetMapOpen(JNIEnv* pEnv, jobject thiz, jboolean open)
	{
		g_pendingPauseAction.store(open == JNI_TRUE ? 3 : 4);
	}
	JNIEXPORT void JNICALL Java_com_samp_mobile_game_SAMP_nativeSetAppPaused(JNIEnv* pEnv, jobject thiz, jboolean paused)
	{
		if (paused == JNI_TRUE) {
			g_bAppBackgrounded.store(true, std::memory_order_release);
		} else {
			g_uIgnoreAutoMapUntilMs.store(NowMonotonicMs() + 1800, std::memory_order_release);
			g_bAppBackgrounded.store(false, std::memory_order_release);
		}
	}
	JNIEXPORT void JNICALL Java_com_samp_mobile_game_SAMP_nativeMapZoom(JNIEnv* pEnv, jobject thiz, jint delta)
	{
		g_pendingMapZoom.fetch_add(static_cast<int>(delta));
	}
	JNIEXPORT void JNICALL Java_com_samp_mobile_game_SAMP_nativeMapRecenter(JNIEnv* pEnv, jobject thiz)
	{
		g_pendingMapRecenter.store(true);
	}
	JNIEXPORT void JNICALL Java_com_samp_mobile_game_SAMP_nativeMapClearWaypoint(JNIEnv* pEnv, jobject thiz)
	{
		g_pendingMapClearWp.store(true);
	}
	JNIEXPORT void JNICALL Java_com_samp_mobile_game_SAMP_nativeMapSetShowHouses(JNIEnv* pEnv, jobject thiz, jboolean show)
	{
		g_bShowHouseIcons.store(show == JNI_TRUE);
	}
	JNIEXPORT void JNICALL Java_com_samp_mobile_game_SAMP_nativeSendTabletAction(JNIEnv* pEnv, jobject thiz, jbyteArray jsonBytes)
	{
		if (!pEnv || !jsonBytes) return;
		jsize len = pEnv->GetArrayLength(jsonBytes);
		if (len <= 0 || len > 1024) return;
		jboolean isCopy = JNI_FALSE;
		jbyte* data = pEnv->GetByteArrayElements(jsonBytes, &isCopy);
		if (!data) return;
		std::string payload(reinterpret_cast<const char*>(data), static_cast<size_t>(len));
		pEnv->ReleaseByteArrayElements(jsonBytes, data, JNI_ABORT);
		std::lock_guard<std::mutex> lock(g_authQueueMutex);
		if (g_pendingAuthPackets.size() < 16) {
			g_pendingAuthPackets.emplace_back(240u, std::move(payload));
		}
	}
	JNIEXPORT void JNICALL Java_com_samp_mobile_game_SAMP_nativeExitGame(JNIEnv* pEnv, jobject thiz)
	{
		g_pendingPauseAction.store(5);
	}
	JNIEXPORT void JNICALL Java_com_samp_mobile_game_SAMP_nativePreviewSkin(JNIEnv* pEnv, jobject thiz, jint skinId, jfloat deltaYaw)
	{
		if (skinId >= 0) {
			g_pendingSkinId.store(static_cast<int>(skinId));
			g_pendingSkinRetries.store(150);
		}
		if (deltaYaw != 0.0f) {
			g_pendingSkinYawX100.fetch_add(static_cast<int>(deltaYaw * 100.0f));
		}
	}
	JNIEXPORT void JNICALL Java_com_samp_mobile_game_SAMP_nativeAuthSubmit(JNIEnv* pEnv, jobject thiz, jint rpcId, jbyteArray jsonBytes)
	{
		if (!pEnv || !jsonBytes) return;
		jsize len = pEnv->GetArrayLength(jsonBytes);
		if (len <= 0 || len > 4096) return;
		jboolean isCopy = JNI_FALSE;
		jbyte* data = pEnv->GetByteArrayElements(jsonBytes, &isCopy);
		if (!data) return;
		std::string payload(reinterpret_cast<const char*>(data), static_cast<size_t>(len));
		pEnv->ReleaseByteArrayElements(jsonBytes, data, JNI_ABORT);

		std::lock_guard<std::mutex> lock(g_authQueueMutex);
		if (g_pendingAuthPackets.size() < 16) {
			g_pendingAuthPackets.emplace_back(static_cast<uint32_t>(rpcId), std::move(payload));
		}
	}
	JNIEXPORT void JNICALL Java_com_samp_mobile_game_SAMP_nativeSetAuthVisible(JNIEnv* pEnv, jobject thiz, jboolean visible)
	{
		bool vis = (visible == JNI_TRUE);
		g_authOverlayOpen.store(vis);
		g_pendingChatVis.store(vis ? 0 : 1);
		if (vis) {
			g_pendingSkinYawReset.store(true);
		} else {
			g_pendingSkinId.store(-1);
			g_pendingSkinRetries.store(0);
			g_pendingSkinYawX100.store(0);
		}
	}
	JNIEXPORT void JNICALL Java_com_samp_mobile_game_SAMP_nativeFamilyAction(JNIEnv* pEnv, jobject thiz, jbyteArray jsonBytes)
	{
		if (!pEnv || !jsonBytes) return;
		jsize len = pEnv->GetArrayLength(jsonBytes);
		if (len <= 0 || len > 4096) return;
		jboolean isCopy = JNI_FALSE;
		jbyte* data = pEnv->GetByteArrayElements(jsonBytes, &isCopy);
		if (!data) return;
		std::string payload(reinterpret_cast<const char*>(data), static_cast<size_t>(len));
		pEnv->ReleaseByteArrayElements(jsonBytes, data, JNI_ABORT);

		std::lock_guard<std::mutex> lock(g_authQueueMutex);
		if (g_pendingAuthPackets.size() < 16) {
			g_pendingAuthPackets.emplace_back(244u, std::move(payload));
		}
	}
	JNIEXPORT void JNICALL Java_com_samp_mobile_game_SAMP_nativeSetFamilyVisible(JNIEnv* pEnv, jobject thiz, jboolean visible)
	{
		bool vis = (visible == JNI_TRUE);
		bool prev = g_familyOverlayOpen.exchange(vis);
		if (prev != vis) {
			g_pendingFamilyLock.store(vis ? 1 : 0);
			g_pendingChatVis.store(vis ? 0 : 1);
		}
	}
	JNIEXPORT void JNICALL Java_com_samp_mobile_game_SAMP_nativeEconAction(JNIEnv* pEnv, jobject thiz, jbyteArray jsonBytes)
	{
		if (!pEnv || !jsonBytes) return;
		jsize len = pEnv->GetArrayLength(jsonBytes);
		if (len <= 0 || len > 4096) return;
		jboolean isCopy = JNI_FALSE;
		jbyte* data = pEnv->GetByteArrayElements(jsonBytes, &isCopy);
		if (!data) return;
		std::string payload(reinterpret_cast<const char*>(data), static_cast<size_t>(len));
		pEnv->ReleaseByteArrayElements(jsonBytes, data, JNI_ABORT);

		std::lock_guard<std::mutex> lock(g_authQueueMutex);
		if (g_pendingAuthPackets.size() < 16) {
			g_pendingAuthPackets.emplace_back(248u, std::move(payload));
		}
	}
	JNIEXPORT void JNICALL Java_com_samp_mobile_game_SAMP_nativeSetEconVisible(JNIEnv* pEnv, jobject thiz, jboolean visible)
	{
		bool vis = (visible == JNI_TRUE);
		bool prev = g_econOverlayOpen.exchange(vis);
		if (prev != vis) {
			g_pendingEconLock.store(vis ? 1 : 0);
			g_pendingChatVis.store(vis ? 0 : 1);
		}
	}
	JNIEXPORT void JNICALL Java_com_samp_mobile_game_SAMP_nativeAdminAction(JNIEnv* pEnv, jobject thiz, jbyteArray jsonBytes)
	{
		if (!pEnv || !jsonBytes) return;
		jsize len = pEnv->GetArrayLength(jsonBytes);
		if (len <= 0 || len > 4096) return;
		jboolean isCopy = JNI_FALSE;
		jbyte* data = pEnv->GetByteArrayElements(jsonBytes, &isCopy);
		if (!data) return;
		std::string payload(reinterpret_cast<const char*>(data), static_cast<size_t>(len));
		pEnv->ReleaseByteArrayElements(jsonBytes, data, JNI_ABORT);

		std::lock_guard<std::mutex> lock(g_authQueueMutex);
		if (g_pendingAuthPackets.size() < 16) {
			g_pendingAuthPackets.emplace_back(246u, std::move(payload));
		}
	}
	JNIEXPORT void JNICALL Java_com_samp_mobile_game_SAMP_nativeSetAdminOverlayMode(JNIEnv* pEnv, jobject thiz, jint mode)
	{
		int nextMode = (mode < 0) ? 0 : (mode > 2 ? 2 : static_cast<int>(mode));
		int prevMode = g_adminOverlayMode.exchange(nextMode);
		if (prevMode != nextMode) {
			if (nextMode == 2) {
				g_pendingAdminLock.store(1);
				g_pendingChatVis.store(0);
			} else if (prevMode == 2) {
				g_pendingAdminLock.store(0);
				g_pendingChatVis.store(1);
			} else {
				// mode 1 (compact /sp): keep pad/camera free and chat visible!
				g_pendingChatVis.store(1);
			}
		}
	}
	JNIEXPORT void JNICALL Java_com_samp_mobile_game_SAMP_nativeApplySettings(
		JNIEnv* pEnv, jobject thiz,
		jint preset, jint resolution, jint drawDist, jint shadows, jint carRef, jint fxQuality,
		jint brightness, jint atmosphere, jint colorBoost,
		jint sensitivity, jboolean invertY, jint steering, jboolean vibration,
		jint sfxVol, jint musicVol, jboolean mute,
		jint fpsLimit, jboolean autoAim)
	{
		if (pSettings) {
			stSettings& s = pSettings->Get();
			s.iGfxPreset = preset;
			s.iResolution = resolution;
			s.iDrawDistance = drawDist;
			s.iShadows = shadows;
			s.iCarReflections = carRef;
			s.iFxQuality = fxQuality;
			s.iBrightness = brightness;
			s.iAtmosphere = atmosphere;
			s.iColorBoost = colorBoost;
			s.iSensitivity = sensitivity;
			s.bInvertY = (invertY == JNI_TRUE);
			s.iSteeringMode = steering;
			s.bVibration = (vibration == JNI_TRUE);
			s.iSfxVolume = sfxVol;
			s.iMusicVolume = musicVol;
			s.bMute = (mute == JNI_TRUE);
			s.iFPSCount = fpsLimit;
			s.bAutoAim = (autoAim == JNI_TRUE);
		}
		g_pendingApplySettings.store(true);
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
	int playerId = 0;
	int ping = 0;
	if (pNetGame && pNetGame->GetPlayerPool())
	{
		if (pNetGame->GetGameState() == GAMESTATE_CONNECTED && pNetGame->GetRakClient())
		{
			pNetGame->UpdatePlayerScoresAndPings();
		}
		online = pNetGame->GetPlayerPool()->GetTotalPlayers();
		playerId = static_cast<int>(pNetGame->GetPlayerPool()->GetLocalPlayerID());
		ping = pNetGame->GetPlayerPool()->GetLocalPlayerPing();
		if (ping < 0) ping = 0;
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

	bool nearVehicle = false;
	if (!inVehicle && pNetGame && pNetGame->GetVehiclePool()) {
		CVehiclePool* vPool = pNetGame->GetVehiclePool();
		VEHICLEID nearest = vPool->FindNearestToLocalPlayerPed();
		CVehicle* veh = vPool->GetAt(nearest);
		if (veh && veh->m_pVehicle && veh->m_pVehicle->GetDistanceFromLocalPlayerPed() <= 8.0f) {
			nearVehicle = true;
		}
	}

	struct HudSnapshot {
		int hp, armour, money, wanted, weaponId, ammoClip, ammoTotal, online, playerId, ping;
		bool inVehicle;
		int speed, gear, carHp;
		bool engineOn, lightsOn, locked;
		int mileage;
		bool aimActive;
		bool nearVehicle;
		bool operator==(const HudSnapshot&) const = default;
	};
	static HudSnapshot s_prev{};
	HudSnapshot cur{
		hp, armour, money, wanted, weaponId, ammoClip, ammoTotal, online, playerId, ping,
		inVehicle, speed, gear, carHp, engineOn, lightsOn, locked, mileage, aimActive, nearVehicle
	};

	if (!s_hasSent || !(cur == s_prev))
	{
		s_prev = cur;
		s_hasSent = true;
		pJavaWrapper->UpdateHud(
			hp, armour, money, wanted, weaponId, ammoClip, ammoTotal, online, playerId, ping,
			inVehicle, speed, gear, carHp, engineOn, lightsOn, locked, mileage, aimActive, nearVehicle);
	}
}

static void FlushPendingDebugChat();

static void ProcessPendingHudActions()
{
	FlushPendingDebugChat();

	int aimState = g_pendingAimState.exchange(-1);
	if (aimState >= 0)
	{
		SetAimToggleState(aimState != 0);
	}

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

	if (g_pendingEnterPassenger.exchange(false) && pGame && pNetGame)
	{
		CPlayerPed* pPed = pGame->FindPlayerPed();
		CVehiclePool* vPool = pNetGame->GetVehiclePool();
		CLocalPlayer* lp = pNetGame->GetPlayerPool() ? pNetGame->GetPlayerPool()->GetLocalPlayer() : nullptr;
		if (pPed && pPed->m_pPed && vPool && lp && !pPed->IsInVehicle())
		{
			VEHICLEID nearest = vPool->FindNearestToLocalPlayerPed();
			CVehicle* veh = vPool->GetAt(nearest);
			if (veh && veh->m_pVehicle && veh->m_pVehicle->GetDistanceFromLocalPlayerPed() <= 8.5f)
			{
				if (pPed->GetCurrentWeapon() == WEAPON_PARACHUTE)
					pPed->SetArmedWeapon(0, false);
				pPed->EnterVehicle(veh->m_dwGTAId, true);
				lp->SendEnterVehicleNotification(nearest, true);
			}
		}
	}

	int cmds = g_pendingCarCmds.exchange(0);
	if (cmds && pNetGame)
	{
		if (cmds & 1) pNetGame->SendChatCommand("/e");
		if (cmds & 2) pNetGame->SendChatCommand("/light");
		if (cmds & 4) pNetGame->SendChatCommand("/lk");
	}

	int padKey = g_pendingPadKey.exchange(-1);
	if (padKey >= 0 && padKey < (ePadKeys::SIZE + 4))
	{
		LocalPlayerKeys.bKeys[padKey] = true;
	}

	if (g_pendingApplySettings.exchange(false))
	{
		ApplyAllEngineSettings();
	}

	// Flush queued outgoing auth/reg/spawn packets (Packet 251: 230/231/232/233) on the game thread
	if (pNetGame)
	{
		std::vector<std::pair<uint32_t, std::string>> toSend;
		{
			std::lock_guard<std::mutex> lock(g_authQueueMutex);
			if (!g_pendingAuthPackets.empty()) {
				toSend.swap(g_pendingAuthPackets);
			}
		}
		for (const auto& pkt : toSend) {
			pNetGame->SendCustomJsonRPC(pkt.first, pkt.second);
		}
	}

	int famLock = g_pendingFamilyLock.exchange(-1);
	if (famLock == 1)
	{
		SaveAndLockPadControls();
	}
	else if (famLock == 0 && !g_bCustomPauseOpen.load() && !g_bCustomMapOpen.load() && !g_econOverlayOpen.load() && g_adminOverlayMode.load() != 2)
	{
		RestorePadControls();
	}

	int econLock = g_pendingEconLock.exchange(-1);
	if (econLock == 1)
	{
		SaveAndLockPadControls();
	}
	else if (econLock == 0 && !g_bCustomPauseOpen.load() && !g_bCustomMapOpen.load() && !g_familyOverlayOpen.load() && g_adminOverlayMode.load() != 2)
	{
		RestorePadControls();
	}

	int admLock = g_pendingAdminLock.exchange(-1);
	if (admLock == 1)
	{
		SaveAndLockPadControls();
	}
	else if (admLock == 0 && !g_bCustomPauseOpen.load() && !g_bCustomMapOpen.load() && !g_familyOverlayOpen.load() && !g_econOverlayOpen.load())
	{
		RestorePadControls();
	}

	int chatVis = g_pendingChatVis.exchange(-1);
	if (chatVis >= 0 && pUI && pUI->chat())
	{
		bool showChat = (chatVis != 0) && !g_authOverlayOpen.load() && !g_familyOverlayOpen.load() && !g_econOverlayOpen.load() && g_adminOverlayMode.load() != 2 && !g_bCustomPauseOpen.load();
		pUI->chat()->setVisible(showChat);
	}

	if (g_pendingSkinYawReset.exchange(false))
	{
		s_skinYawInited = false;
	}

	// Live 3D skin preview from game cache during Registration
	int wantSkin = g_pendingSkinId.load();
	if (wantSkin >= 0 && pGame)
	{
		CPlayerPed* pPed = pGame->FindPlayerPed();
		if (pPed && pPed->m_pPed)
		{
			if (static_cast<int>(pPed->m_pPed->m_nModelIndex) != wantSkin)
			{
				pPed->SetModelIndex(static_cast<uint>(wantSkin));
			}
			if (static_cast<int>(pPed->m_pPed->m_nModelIndex) == wantSkin)
			{
				if (s_skinYawInited) {
					pPed->SetTargetRotation(s_skinPreviewYaw);
				}
				g_pendingSkinId.compare_exchange_strong(wantSkin, -1);
			}
			else
			{
				int rem = g_pendingSkinRetries.fetch_sub(1) - 1;
				if (rem <= 0) {
					g_pendingSkinId.compare_exchange_strong(wantSkin, -1);
				}
			}
		}
	}

	int yawX100 = g_pendingSkinYawX100.exchange(0);
	if (yawX100 != 0 && pGame)
	{
		CPlayerPed* pPed = pGame->FindPlayerPed();
		if (pPed && pPed->m_pPed)
		{
			if (!s_skinYawInited) {
				s_skinPreviewYaw = pPed->m_pPed->m_fCurrentRotation * (180.0f / 3.14159265f);
				s_skinYawInited = true;
			}
			s_skinPreviewYaw += static_cast<float>(yawX100) * 0.01f;
			while (s_skinPreviewYaw < 0.0f) s_skinPreviewYaw += 360.0f;
			while (s_skinPreviewYaw >= 360.0f) s_skinPreviewYaw -= 360.0f;
			pPed->SetTargetRotation(s_skinPreviewYaw);
		}
	}

	int pauseAct = g_pendingPauseAction.exchange(0);
	if (pauseAct == 1) {
		OpenCustomPauseMenu();
	} else if (pauseAct == 2) {
		ResumeFromCustomPause();
	} else if (pauseAct == 3) {
		SetCustomMapOpen(true);
	} else if (pauseAct == 4) {
		ResumeFromCustomPause();
	} else if (pauseAct == 5) {
		if (pGame) pGame->bIsGameExiting = true;
		if (pNetGame && pNetGame->GetRakClient()) {
			pNetGame->GetRakClient()->Disconnect(0);
		}
		if (pJavaWrapper) pJavaWrapper->exitGame();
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

static std::mutex g_logMutex;
static FILE* g_sampLogFile = nullptr;
static FILE* g_chatLogFile = nullptr;
static FILE* g_voiceLogFile = nullptr;
static std::mutex g_debugChatMutex;
static std::deque<std::string> g_pendingDebugChat;

static void WriteLogLine(FILE*& fp, const char* pathSuffix, const char* fileName, const char* mode, const char* msg)
{
	std::lock_guard<std::mutex> lock(g_logMutex);
	if (fp == nullptr && g_pszStorage != nullptr)
	{
		char path[512];
		int n = fileName
			? snprintf(path, sizeof(path), "%s%s%s", g_pszStorage, pathSuffix, fileName)
			: snprintf(path, sizeof(path), "%s%s", g_pszStorage, pathSuffix);
		if (n > 0 && static_cast<size_t>(n) < sizeof(path))
		{
			fp = fopen(path, mode);
		}
	}
	if (fp == nullptr) return;
	fprintf(fp, "%s\n", msg);
	fflush(fp);
}

static void FlushPendingDebugChat()
{
	if (!pUI || !pUI->chat()) return;
	std::deque<std::string> local;
	{
		std::lock_guard<std::mutex> lock(g_debugChatMutex);
		if (g_pendingDebugChat.empty()) return;
		local.swap(g_pendingDebugChat);
	}
	for (const std::string& msg : local)
	{
		if (pUI && pUI->chat())
		{
			pUI->chat()->addDebugMessage("%s", msg.c_str());
		}
	}
}

void FLog(const char* fmt, ...)
{
	char buffer[0xFF];
	memset(buffer, 0, sizeof(buffer));

	va_list arg;
	va_start(arg, fmt);
	vsnprintf(buffer, sizeof(buffer), fmt, arg);
	va_end(arg);

	LOGI("%s", buffer);
	firebase::crashlytics::Log(buffer);
	WriteLogLine(g_sampLogFile, "/samp_log.txt", nullptr, "a", buffer);
}

void ChatLog(const char* fmt, ...)
{
	char buffer[0xFF];
	memset(buffer, 0, sizeof(buffer));

	va_list arg;
	va_start(arg, fmt);
	vsnprintf(buffer, sizeof(buffer), fmt, arg);
	va_end(arg);

	WriteLogLine(g_chatLogFile, "/chat_log.txt", nullptr, "a", buffer);
}

void MyLog(const char* fmt, ...)
{
	char buffer[0xFF];
	memset(buffer, 0, sizeof(buffer));

	va_list arg;
	va_start(arg, fmt);
	vsnprintf(buffer, sizeof(buffer), fmt, arg);
	va_end(arg);

	WriteLogLine(g_sampLogFile, "/samp_log.txt", nullptr, "a", buffer);
}

void MyLog2(const char* fmt, ...)
{
	char buffer[0xFF];
	memset(buffer, 0, sizeof(buffer));

	va_list arg;
	va_start(arg, fmt);
	vsnprintf(buffer, sizeof(buffer), fmt, arg);
	va_end(arg);

	{
		std::lock_guard<std::mutex> lock(g_debugChatMutex);
		if (g_pendingDebugChat.size() >= 64)
		{
			g_pendingDebugChat.pop_front();
		}
		g_pendingDebugChat.emplace_back(buffer);
	}
	WriteLogLine(g_sampLogFile, "/samp_log.txt", nullptr, "a", buffer);
}

void LogVoice(const char* fmt, ...)
{
	char buffer[0xFF];
	memset(buffer, 0, sizeof(buffer));

	va_list arg;
	va_start(arg, fmt);
	vsnprintf(buffer, sizeof(buffer), fmt, arg);
	va_end(arg);

	__android_log_write(ANDROID_LOG_INFO, "AXL", buffer);
	WriteLogLine(g_voiceLogFile, "SAMP/", SV::kLogFileName, "w", buffer);
}