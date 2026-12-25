#include "main.h"
#include "settings.h"
#include "vendor/inih/cpp/INIReader.h"

#include "vendor/SimpleIni/SimpleIni.h"
#include "game/game.h"

extern CGame *pGame;

namespace {
void CopyBounded(char* dst, size_t dstSize, const std::string& src)
{
	if (!dst || dstSize == 0) return;
	snprintf(dst, dstSize, "%s", src.c_str());
}
} // namespace

CSettings::CSettings()
{
	FLog("Loading settings..");	

	char path[512];
	snprintf(path, sizeof(path), "%sSAMP/settings.ini", g_pszStorage ? g_pszStorage : "");

	INIReader reader(path);

	if(reader.ParseError() < 0)
	{
		FLog("Error: can't load %s, using defaults", path);
	}

	// client
	char defNick[32];
	snprintf(defNick, sizeof(defNick), "__android_%d%d", rand() % 1000, rand() % 1000);
	CopyBounded(m_Settings.szNickName, sizeof(m_Settings.szNickName), reader.Get("client", "name", defNick));
	CopyBounded(m_Settings.szHost, sizeof(m_Settings.szHost), reader.Get("client", "host", "188.127.241.74"));
	CopyBounded(m_Settings.szPassword, sizeof(m_Settings.szPassword), reader.Get("client", "password", ""));
	CopyBounded(m_Settings.szVersion, sizeof(m_Settings.szVersion), reader.Get("client", "version", "0.3.7"));
	m_Settings.iPort = reader.GetInteger("client", "port", 3428);
    m_Settings.bAutoAim = reader.GetBoolean("client", "autoaim", false);

	// debug
	m_Settings.bDebug = reader.GetBoolean("debug", "debug", false);
	m_Settings.bOnline = reader.GetBoolean("debug", "online", true);

	// gui
	CopyBounded(m_Settings.szFont, sizeof(m_Settings.szFont), reader.Get("gui", "Font", "arial.ttf"));
	m_Settings.fFontSize = reader.GetReal("gui", "FontSize", 30.0f);
	m_Settings.iFontOutline = reader.GetInteger("gui", "FontOutline", 2);

	// chat
	m_Settings.fChatPosX = reader.GetReal("gui", "ChatPosX", 325.0f);
	m_Settings.fChatPosY = reader.GetReal("gui", "ChatPosY", 25.0f);
	m_Settings.fChatSizeX = reader.GetReal("gui", "ChatSizeX", 1150.0f);
	m_Settings.fChatSizeY = reader.GetReal("gui", "ChatSizeY", 220.0f);
	m_Settings.iChatMaxMessages = reader.GetInteger("gui", "ChatMaxMessages", 6);

	// spawnscreen
	m_Settings.fSpawnScreenPosX = reader.GetReal("gui", "SpawnScreenPosX", 660.0f);
	m_Settings.fSpawnScreenPosY = reader.GetReal("gui", "SpawnScreenPosY", 950.0f);
	m_Settings.fSpawnScreenSizeX = reader.GetReal("gui", "SpawnScreenSizeX", 600.0f);
	m_Settings.fSpawnScreenSizeY = reader.GetReal("gui", "SpawnScreenSizeY", 100.0f);

	// nametags
	m_Settings.fHealthBarWidth = reader.GetReal("gui", "HealthBarWidth", 100.0f);
	m_Settings.fHealthBarHeight = reader.GetReal("gui", "HealthBarHeight", 10.0f);

	// scoreboard
	m_Settings.fScoreBoardSizeX = reader.GetReal("gui", "ScoreBoardSizeX", 846.0f);
	m_Settings.fScoreBoardSizeY = reader.GetReal("gui", "ScoreBoardSizeY", 614.0f);

	// passenger
	m_Settings.bPassengerUseTexture = reader.GetBoolean("gui", "PassengerUseTexture", true);
	m_Settings.fPassengerTextureSize = reader.GetReal("gui", "PassengerTextureSize", 30.0f);
	m_Settings.fPassengerTextureX = reader.GetReal("gui", "PassengerTexturePosX", 120.0f);
	m_Settings.fPassengerTextureY = reader.GetReal("gui", "PassengerTexturePosY", 430.0f);

	m_Settings.iDialog = reader.GetBoolean("gui", "Dialog", true);

	m_Settings.bVoiceChatEnable = reader.GetBoolean("gui", "VoiceChatEnable", true);
	m_Settings.iVoiceChatKey = reader.GetInteger("gui", "VoiceChatKey", 66);
	m_Settings.fVoiceChatSize = reader.GetReal("gui", "VoiceChatSize", 30.0f);
	m_Settings.fVoiceChatPosX = reader.GetReal("gui", "VoiceChatPosX", 1520.0f);
	m_Settings.fVoiceChatPosY = reader.GetReal("gui", "VoiceChatPosY", 480.0f);

	m_Settings.iAndroidKeyboard = reader.GetBoolean("gui", "androidkeyboard", true);
	m_Settings.iFirstPerson = reader.GetBoolean("gui", "firstperson", true);
	m_Settings.iCutout = reader.GetBoolean("gui", "cutout", false);
	m_Settings.iFPSCounter = reader.GetBoolean("gui", "fps", false);
	m_Settings.iFPSCount = reader.GetInteger("gui", "FPSLimit", 60);
	m_Settings.iHPArmourText = reader.GetBoolean("gui", "hparmourtext", false);
	m_Settings.iOutfitGuns = reader.GetBoolean("gui", "outfitguns", false);
	m_Settings.iPCMoney = reader.GetBoolean("gui", "pcmoney", false);
	m_Settings.iRadarRect = reader.GetBoolean("gui", "radarrect", false);
	m_Settings.iSkyBox = reader.GetBoolean("gui", "skybox", false);
	m_Settings.iSnow = reader.GetBoolean("gui", "snow", false);

	// graphics
	m_Settings.iGfxPreset = (int)reader.GetInteger("graphics", "preset", 2);
	m_Settings.iResolution = (int)reader.GetInteger("graphics", "resolution", 90);
	m_Settings.iDrawDistance = (int)reader.GetInteger("graphics", "draw_distance", 85);
	m_Settings.iShadows = (int)reader.GetInteger("graphics", "shadows", 2);
	m_Settings.iCarReflections = (int)reader.GetInteger("graphics", "car_reflections", 2);
	m_Settings.iFxQuality = (int)reader.GetInteger("graphics", "fx_quality", 2);
	m_Settings.iBrightness = (int)reader.GetInteger("graphics", "brightness", 62);
	m_Settings.iAtmosphere = (int)reader.GetInteger("graphics", "atmosphere", 2);
	m_Settings.iColorBoost = (int)reader.GetInteger("graphics", "color_boost", 55);

	// controls
	m_Settings.iSensitivity = (int)reader.GetInteger("controls", "sensitivity", 50);
	m_Settings.bInvertY = reader.GetBoolean("controls", "invert_y", false);
	m_Settings.iSteeringMode = (int)reader.GetInteger("controls", "steering", 1);
	m_Settings.bVibration = reader.GetBoolean("controls", "vibration", true);

	// audio
	m_Settings.iSfxVolume = (int)reader.GetInteger("audio", "sfx_volume", 80);
	m_Settings.iMusicVolume = (int)reader.GetInteger("audio", "music_volume", 60);
	m_Settings.bMute = reader.GetBoolean("audio", "mute", false);
	FLog("Settings loaded.");
}

const stSettings& CSettings::GetReadOnly()
{
    return m_Settings;
}

stSettings& CSettings::GetWrite()
{
    return m_Settings;
}