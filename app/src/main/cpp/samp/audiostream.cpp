#include <atomic>
#include <cstring>
#include <memory>
#include <mutex>
#include <pthread.h>
#include <unistd.h>
#include "audiostream.h"
#include "log.h"
#include "game/game.h"
#include "../main.h"
#include "../vendor/bass/bass.h"

extern CGame* pGame;

namespace {
struct StreamRequest {
	uint64_t gen;
	char url[256 + 1];
};

std::atomic<uint64_t> g_streamGen{0};
std::mutex g_streamMutex;
HSTREAM g_activeStream = 0;
char g_szAudioStreamUrl[256 + 1]{};
float g_fAudioStreamX = 0.0f;
float g_fAudioStreamY = 0.0f;
float g_fAudioStreamZ = 0.0f;
float g_fAudioStreamRadius = 0.0f;
bool g_audioStreamUsePos = false;
int g_lastVolume = -1;
} // namespace

void* audioStreamThread(void* arg)
{
	std::unique_ptr<StreamRequest> req(static_cast<StreamRequest*>(arg));
	if (!req || g_streamGen.load() != req->gen)
	{
		return nullptr;
	}

	HSTREAM stream = BASS_StreamCreateURL(req->url, 0, 0x940000, nullptr, nullptr);
	if (!stream)
	{
		return nullptr;
	}

	{
		std::lock_guard<std::mutex> lock(g_streamMutex);
		if (g_streamGen.load() != req->gen)
		{
			BASS_StreamFree(stream);
			return nullptr;
		}
		g_activeStream = stream;
	}

	BASS_ChannelPlay(stream, 0);

	while (g_streamGen.load() == req->gen)
	{
		usleep(50000);
	}

	{
		std::lock_guard<std::mutex> lock(g_streamMutex);
		if (g_activeStream == stream)
		{
			g_activeStream = 0;
		}
		BASS_ChannelStop(stream);
		BASS_StreamFree(stream);
	}
	return nullptr;
}

CAudioStream::CAudioStream()
{
	m_bInited = false;
}

bool CAudioStream::Initialize()
{
	{
		std::lock_guard<std::mutex> lock(g_streamMutex);
		g_activeStream = 0;
	}
	g_lastVolume = -1;

	BASS_SetConfigPtr(16, "SA-MP/0.3");
	BASS_SetConfig(21, 1);      // BASS_CONFIG_NET_PLAYLIST
	BASS_SetConfig(11, 10000);  // BASS_CONFIG_NET_TIMEOUT

	m_bInited = true;
	return true;
}

void CAudioStream::Process()
{
	if (!m_bInited || !pGame) return;

	bool hasStream = false;
	{
		std::lock_guard<std::mutex> lock(g_streamMutex);
		hasStream = (g_activeStream != 0);
	}

	if (hasStream)
	{
		int vol = pGame->IsGamePaused() ? 0 : 5000;
		if (vol != g_lastVolume)
		{
			BASS_SetConfig(5, vol);
			g_lastVolume = vol;
		}
	}
}

bool CAudioStream::Play(const char* szUrl, float fX, float fY, float fZ, float fRadius, bool bUsePos)
{
	if (!m_bInited || !szUrl || szUrl[0] == '\0') return false;

	FLog("Play: %s", szUrl);
	Stop(false);

	uint64_t nextGen = g_streamGen.fetch_add(1) + 1;
	auto req = std::make_unique<StreamRequest>();
	req->gen = nextGen;
	strncpy(req->url, szUrl, sizeof(req->url) - 1);
	req->url[sizeof(req->url) - 1] = '\0';

	memset(g_szAudioStreamUrl, 0, sizeof(g_szAudioStreamUrl));
	strncpy(g_szAudioStreamUrl, req->url, sizeof(g_szAudioStreamUrl) - 1);

	g_fAudioStreamX = fX;
	g_fAudioStreamY = fY;
	g_fAudioStreamZ = fZ;
	g_fAudioStreamRadius = fRadius;
	g_audioStreamUsePos = bUsePos;
	g_lastVolume = -1;

	pthread_t thread{};
	if (pthread_create(&thread, nullptr, audioStreamThread, req.get()) == 0)
	{
		req.release();
		pthread_detach(thread);
		return true;
	}
	return false;
}

// 0.3.7
bool CAudioStream::Stop(bool bWaitThread)
{
	(void)bWaitThread;
	FLog("Stop: %s", g_szAudioStreamUrl);
	if (!m_bInited)
		return false;

	g_streamGen.fetch_add(1);

	std::lock_guard<std::mutex> lock(g_streamMutex);
	if (g_activeStream)
	{
		BASS_ChannelStop(g_activeStream);
	}
	return true;
}
