#include "../main.h"
#include <cerrno>
#include <climits>
#include "../game/game.h"
#include "netgame.h"
#include "../game/GraphicsTweaks.h"
#include "../gui/gui.h"
#include "../audiostream.h"

// voice
#include "../voice_new/MicroIcon.h"
#include "../voice_new/SpeakerList.h"
#include "../voice_new/Network.h"
#include "java/jniutil.h"

//#define AUTH_BS "39FB2DEEDB49ACFB8D4EECE6953D2507988CCCF4410"//main
#define AUTH_BS "E02262CF28BC542486C558D4BE9EFB716592AFAF8B"

extern UI* pUI;
extern CGame* pGame;
extern CAudioStream* pAudioStream;
//extern CVoice* pVoice;

int iNetModeNormalOnFootSendRate = 30;
int iNetModeNormalInCarSendRate = 25;
int iNetModeFiringSendRate = 25;
int iNetModeSendMultiplier = 2;

void RegisterRPCs(RakClientInterface *pRakClient);
void UnregisterRPCs(RakClientInterface *pRakClient);
void RegisterScriptRPCs(RakClientInterface *pRakClient);
void UnregisterScriptRPCs(RakClientInterface *pRakClient);

void InstallVehicleEngineLightPatches();

// 0.3.7
unsigned char GetPacketID(Packet *p)
{
	if (!p || !p->data || p->length == 0) return 255;

	if ((unsigned char)p->data[0] == ID_TIMESTAMP)
	{
		const size_t minLen = sizeof(unsigned char) + sizeof(unsigned long) + 1;
		if (p->length < minLen) return 255;
		return (unsigned char)p->data[sizeof(unsigned char) + sizeof(unsigned long)];
	}
	return (unsigned char)p->data[0];
}

extern CJavaWrapper *pJavaWrapper;

CNetGame::CNetGame(const char* szHostOrIp, int iPort, const char *szPlayerName, const char* szPass)
{
	FLog("CNetGame initializing..");

	// voice
	//Network::OnRaknetConnect(szHostOrIp, iPort);

	//MyLog2("Voice connect %s:%d", szHostOrIp, iPort);
	//MyLog2("Voice connect %s:%d", szHostOrIp, iPort);
	//MyLog2("Voice connect %s:%d", szHostOrIp, iPort);

	m_pNetSet = new NET_SETTINGS;
	memset(m_szHostName, 0, 256);
	memset(m_szHostOrIp, 0, 256);

	strcpy(m_szHostName, "SA-MP");
	strncpy(m_szHostOrIp, szHostOrIp, sizeof(m_szHostOrIp) - 1);
	m_szHostOrIp[sizeof(m_szHostOrIp) - 1] = '\0';
	m_iPort = iPort;

	m_pRakClient = RakNetworkFactory::GetRakClientInterface();
	InitializePools();

	GetPlayerPool()->SetLocalPlayerName(szPlayerName);

	RegisterRPCs(m_pRakClient);
	RegisterScriptRPCs(m_pRakClient);
	m_pRakClient->SetPassword(szPass);

	memset(m_dwMapIcon, 0, sizeof(m_dwMapIcon));
	memset(m_MapIconInfo, 0, sizeof(m_MapIconInfo));

	pGame->EnableClock(false);
	pGame->EnableZoneNames(false);

	m_pNetSet->iDeathDropMoney = 0;
	m_pNetSet->iSpawnsAvailable = 0;
	m_pNetSet->bNameTagLOS = 0;
	m_pNetSet->byteHoldTime = true;
	m_pNetSet->bUseCJWalk = 0;
	m_pNetSet->bDisableInteriorEnterExits = 0;
	m_pNetSet->bZoneNames = false;
	m_pNetSet->bInstagib = false;
	m_pNetSet->fNameTagDrawDistance = 70.0f;
	m_pNetSet->bFriendlyFire = true;
	m_pNetSet->byteWorldTime_Hour = 12;
	m_pNetSet->byteWorldTime_Minute = 0;
	m_pNetSet->byteWeather = 1;
	m_pNetSet->fGravity = 0.008f;
	m_bNameTagStatus = true;

	m_dwLastConnectAttempt = GetTickCount();
	m_dwConnectStartTick = m_dwLastConnectAttempt;
	SetGameState(GAMESTATE_WAIT_CONNECT);
	m_bLanMode = false;

    if (pJavaWrapper) pJavaWrapper->UpdateLoadingScreen(88, "Подключение к серверу");

    const char* sampVer = SAMP_VERSION;
    if(pSettings)
        sampVer = pSettings->Get().szVersion;

	if (pUI) pUI->chat()->addDebugMessage("{1ED760}[Green City RP]{FFFFFF} Подготовка игрового мира...");
}
// 0.3.7
CNetGame::~CNetGame()
{
	// voice
	//Network::OnRaknetDisconnect();

	m_pRakClient->Disconnect(0);
	UnregisterRPCs(m_pRakClient);
	UnregisterScriptRPCs(m_pRakClient);
	RakNetworkFactory::DestroyRakClientInterface(m_pRakClient);

	UninitializePools();

	if (m_pNetSet) {
		delete m_pNetSet;
		m_pNetSet = nullptr;
	}
}

void CNetGame::InitializePools()
{
	m_pPools = new NET_POOLS;
	m_pPools->pPlayerPool = new CPlayerPool();
	m_pPools->pVehiclePool = new CVehiclePool();
	m_pPools->pGangZonePool = new CGangZonePool();
	m_pPools->pPickupPool = new CPickupPool();
	m_pPools->pObjectPool = new CObjectPool();
	m_pPools->pTextLabelPool = new C3DTextLabelPool();
	m_pPools->pTextDrawPool = new CTextDrawPool();
	m_pPools->pActorPool = new CActorPool();
	m_pPools->pMenuPool = new CMenuPool();
	m_pPools->pPlayerBubblePool = new CPlayerBubblePool();
}

void CNetGame::UninitializePools()
{
	if (!m_pPools) {
		return;
	}

	if (m_pPools->pPlayerPool) {
		delete m_pPools->pPlayerPool;
		m_pPools->pPlayerPool = nullptr;
	}

	if (m_pPools->pVehiclePool) {
		delete m_pPools->pVehiclePool;
		m_pPools->pVehiclePool = nullptr;
	}

	if (m_pPools->pGangZonePool) {
		delete m_pPools->pGangZonePool;
		m_pPools->pGangZonePool = nullptr;
	}

	if (m_pPools->pPickupPool) {
		delete m_pPools->pPickupPool;
		m_pPools->pPickupPool = nullptr;
	}

	if (m_pPools->pObjectPool) {
		delete m_pPools->pObjectPool;
		m_pPools->pObjectPool = nullptr;
	}

	if (m_pPools->pTextLabelPool) {
		delete m_pPools->pTextLabelPool;
		m_pPools->pTextLabelPool = nullptr;
	}

	if (m_pPools->pTextDrawPool) {
		delete m_pPools->pTextDrawPool;
		m_pPools->pTextDrawPool = nullptr;
	}

	if (m_pPools->pActorPool) {
		delete m_pPools->pActorPool;
		m_pPools->pActorPool = nullptr;
	}

	if (m_pPools->pMenuPool) {
		delete m_pPools->pMenuPool;
		m_pPools->pMenuPool = nullptr;
	}

	if (m_pPools->pPlayerBubblePool)
	{
		delete m_pPools->pPlayerBubblePool;
		m_pPools->pPlayerBubblePool = nullptr;
	}

	delete m_pPools;
	m_pPools = nullptr;
}

void CNetGame::Process()
{
	// Drain incoming network packets every frame (no artificial 30 Hz stall) for smoother sync
	UpdateNetwork();
	if (m_pNetSet->byteHoldTime) {
		pGame->SetWorldTime(m_pNetSet->byteWorldTime_Hour, m_pNetSet->byteWorldTime_Minute);
	}

	//pGame->PreloadObjectsAnims();

	if (GetGameState() == GAMESTATE_CONNECTED) {
		ProcessPools();
	}
	else {
		ProcessLoadingScreen();
		if (pJavaWrapper && (GetTickCount() - m_dwConnectStartTick) > 6500) {
			pJavaWrapper->UpdateLoadingScreen(100, "Готово");
			pJavaWrapper->HideLoadingScreen();
		}
	}

	if (GetGameState() == GAMESTATE_WAIT_CONNECT) {
		ProcessConnecting();
	}
}

void CNetGame::UpdateNetwork()
{
	bool breakStatus = false;
	Packet *pkt = nullptr;
	unsigned char packetIdentifier;

	while (pkt = m_pRakClient->Receive())
	{
		packetIdentifier = GetPacketID(pkt);

		switch (packetIdentifier) {
            case ID_AUTH_KEY:
                Packet_AuthKey(pkt);
                break;

            case ID_CONNECTION_ATTEMPT_FAILED:
                Packet_ConnectAttemptFailed(pkt);
                break;

            case ID_NO_FREE_INCOMING_CONNECTIONS:
                Packet_NoFreeIncomingConnections(pkt);
                break;

            case ID_DISCONNECTION_NOTIFICATION:
                Packet_DisconnectionNotification(pkt);
                //SetGameState(GAMESTATE_WAIT_CONNECT);
                break;

            case ID_CONNECTION_LOST:
                Packet_ConnectionLost(pkt);
                break;

            case ID_CONNECTION_REQUEST_ACCEPTED:
                Packet_ConnectionSucceeded(pkt);
                break;

            case ID_FAILED_INITIALIZE_ENCRIPTION:
                Packet_FailedInitializeEncription(pkt);
                break;

            case ID_CONNECTION_BANNED:
                Packet_ConnectionBanned(pkt);
                SetGameState(GAMESTATE_WAIT_CONNECT);
                break;

            case ID_INVALID_PASSWORD:
                Packet_InvalidPassword(pkt);
                break;

            case ID_VEHICLE_SYNC:
                Packet_VehicleSync(pkt);
                break;

            case ID_AIM_SYNC:
                Packet_AimSync(pkt);
                break;

            case ID_BULLET_SYNC:
                Packet_BulletSync(pkt);
                break;

            case ID_PLAYER_SYNC:
                Packet_PlayerSync(pkt);
                break;

            case ID_MARKERS_SYNC:
                Packet_MarkerSync(pkt);
                break;

            case ID_UNOCCUPIED_SYNC:
                Packet_UnoccupiedSync(pkt);
                break;

            case ID_TRAILER_SYNC:
                Packet_TrailerSync(pkt);
                break;

            case ID_PASSENGER_SYNC:
                Packet_PassengerSync(pkt);
                break;

            case Network::kRaknetPacketId: {
                Network::OnRaknetReceive(pkt);
                break;
            }

            case 251:
                Packet_CustomRPC(pkt);
                break;
        }

		// voice
		/*if (!Network::OnRaknetReceive(*pkt)) {
			return;
		}*/

		m_pRakClient->DeallocatePacket(pkt);
	}
}

namespace {

bool IsValidUtf8String(const std::string& s) {
    size_t i = 0;
    const size_t n = s.size();
    while (i < n) {
        unsigned char c = static_cast<unsigned char>(s[i]);
        if (c < 0x80) {
            ++i;
        } else if ((c & 0xE0) == 0xC0) {
            if (c < 0xC2 || i + 1 >= n) return false;
            unsigned char c1 = static_cast<unsigned char>(s[i + 1]);
            if ((c1 & 0xC0) != 0x80) return false;
            i += 2;
        } else if ((c & 0xF0) == 0xE0) {
            if (i + 2 >= n) return false;
            unsigned char c1 = static_cast<unsigned char>(s[i + 1]);
            unsigned char c2 = static_cast<unsigned char>(s[i + 2]);
            if ((c1 & 0xC0) != 0x80 || (c2 & 0xC0) != 0x80) return false;
            if (c == 0xE0 && c1 < 0xA0) return false;   // overlong
            if (c == 0xED && c1 >= 0xA0) return false;  // UTF-16 surrogates U+D800..U+DFFF
            i += 3;
        } else if ((c & 0xF8) == 0xF0) {
            if (c > 0xF4 || i + 3 >= n) return false;
            unsigned char c1 = static_cast<unsigned char>(s[i + 1]);
            unsigned char c2 = static_cast<unsigned char>(s[i + 2]);
            unsigned char c3 = static_cast<unsigned char>(s[i + 3]);
            if ((c1 & 0xC0) != 0x80 || (c2 & 0xC0) != 0x80 || (c3 & 0xC0) != 0x80) return false;
            if (c == 0xF0 && c1 < 0x90) return false;   // overlong
            if (c == 0xF4 && c1 >= 0x90) return false;  // > U+10FFFF
            i += 4;
        } else {
            return false;
        }
    }
    return true;
}

void AppendUtf8Codepoint(std::string& out, uint32_t cp) {
    if (cp <= 0x7F) {
        out.push_back(static_cast<char>(cp));
    } else if (cp <= 0x7FF) {
        out.push_back(static_cast<char>(0xC0 | (cp >> 6)));
        out.push_back(static_cast<char>(0x80 | (cp & 0x3F)));
    } else if (cp <= 0xFFFF) {
        out.push_back(static_cast<char>(0xE0 | (cp >> 12)));
        out.push_back(static_cast<char>(0x80 | ((cp >> 6) & 0x3F)));
        out.push_back(static_cast<char>(0x80 | (cp & 0x3F)));
    } else if (cp <= 0x10FFFF) {
        out.push_back(static_cast<char>(0xF0 | (cp >> 18)));
        out.push_back(static_cast<char>(0x80 | ((cp >> 12) & 0x3F)));
        out.push_back(static_cast<char>(0x80 | ((cp >> 6) & 0x3F)));
        out.push_back(static_cast<char>(0x80 | (cp & 0x3F)));
    }
}

int HexVal(char ch) {
    if (ch >= '0' && ch <= '9') return ch - '0';
    if (ch >= 'a' && ch <= 'f') return ch - 'a' + 10;
    if (ch >= 'A' && ch <= 'F') return ch - 'A' + 10;
    return -1;
}

bool ParseHex4(const std::string& json, size_t pos, uint32_t& out) {
    if (pos + 4 > json.size()) return false;
    uint32_t v = 0;
    for (int k = 0; k < 4; ++k) {
        int h = HexVal(json[pos + k]);
        if (h < 0) return false;
        v = (v << 4) | static_cast<uint32_t>(h);
    }
    out = v;
    return true;
}

size_t FindJsonValuePos(const std::string& json, const char* key) {
    std::string needle = std::string("\"") + key + "\"";
    size_t pos = 0;
    int depth = 0;
    while (pos < json.size()) {
        char ch = json[pos];
        if (ch == '{' || ch == '[') {
            ++depth;
            ++pos;
            continue;
        }
        if (ch == '}' || ch == ']') {
            if (depth > 0) --depth;
            ++pos;
            continue;
        }
        if (ch == '"') {
            if (depth == 1 && json.compare(pos, needle.size(), needle) == 0) {
                size_t cur = pos + needle.size();
                while (cur < json.size() && (json[cur] == ' ' || json[cur] == '\t' || json[cur] == '\r' || json[cur] == '\n')) ++cur;
                if (cur < json.size() && json[cur] == ':') {
                    ++cur;
                    while (cur < json.size() && (json[cur] == ' ' || json[cur] == '\t' || json[cur] == '\r' || json[cur] == '\n')) ++cur;
                    return cur;
                }
            }
            // Skip quoted string properly
            ++pos;
            while (pos < json.size()) {
                if (json[pos] == '\\' && pos + 1 < json.size()) pos += 2;
                else if (json[pos] == '"') { ++pos; break; }
                else ++pos;
            }
            continue;
        }
        ++pos;
    }
    return std::string::npos;
}

bool JsonGetString(const std::string& json, const char* key, std::string& out) {
    size_t pos = FindJsonValuePos(json, key);
    if (pos == std::string::npos || pos >= json.size() || json[pos] != '"') return false;
    ++pos;
    out.clear();
    while (pos < json.size()) {
        char ch = json[pos++];
        if (ch == '"') return true;
        if (ch == '\\' && pos < json.size()) {
            char esc = json[pos++];
            switch (esc) {
                case '"':  out.push_back('"'); break;
                case '\\': out.push_back('\\'); break;
                case '/':  out.push_back('/'); break;
                case 'b':  out.push_back('\b'); break;
                case 'f':  out.push_back('\f'); break;
                case 'n':  out.push_back('\n'); break;
                case 'r':  out.push_back('\r'); break;
                case 't':  out.push_back('\t'); break;
                case 'u': {
                    uint32_t cp = 0;
                    if (ParseHex4(json, pos, cp)) {
                        pos += 4;
                        if (cp >= 0xD800 && cp <= 0xDBFF) {
                            if (pos + 6 <= json.size() && json[pos] == '\\' && json[pos + 1] == 'u') {
                                uint32_t lo = 0;
                                if (ParseHex4(json, pos + 2, lo) && lo >= 0xDC00 && lo <= 0xDFFF) {
                                    cp = 0x10000 + (((cp - 0xD800) << 10) | (lo - 0xDC00));
                                    pos += 6;
                                } else {
                                    cp = 0xFFFD;
                                }
                            } else {
                                cp = 0xFFFD;
                            }
                        } else if (cp >= 0xDC00 && cp <= 0xDFFF) {
                            cp = 0xFFFD;
                        }
                        AppendUtf8Codepoint(out, cp);
                    }
                    break;
                }
                default: out.push_back(esc); break;
            }
        } else {
            out.push_back(ch);
        }
    }
    return false;
}

bool JsonGetInt(const std::string& json, const char* key, int& out) {
    size_t pos = FindJsonValuePos(json, key);
    if (pos == std::string::npos || pos >= json.size()) return false;
    const char* start = json.c_str() + pos;
    char* end = nullptr;
    errno = 0;
    long val = strtol(start, &end, 10);
    if (end == start || errno == ERANGE || val < INT_MIN || val > INT_MAX) return false;
    char trail = *end;
    if (trail != '\0' && trail != ' ' && trail != '\t' && trail != '\r' && trail != '\n' &&
        trail != ',' && trail != '}' && trail != ']') {
        return false;
    }
    out = static_cast<int>(val);
    return true;
}

bool ReadCustomJsonPayload(RakNet::BitStream& bs, std::string& outUtf8, uint16_t maxLen = 4096) {
    uint16_t jsonLen = 0;
    if (!bs.Read(jsonLen)) return false;
    if (jsonLen == 0 || jsonLen > maxLen) return false;
    if (bs.GetNumberOfUnreadBits() < static_cast<uint32_t>(jsonLen) * 8u) return false;

    std::string raw(jsonLen, '\0');
    if (!bs.Read(&raw[0], jsonLen)) return false;

    // Strip trailing NULs just in case a sender included one
    while (!raw.empty() && raw.back() == '\0') raw.pop_back();
    if (raw.empty()) return false;

    if (IsValidUtf8String(raw)) {
        outUtf8 = std::move(raw);
    } else {
        outUtf8 = Encoding::cp2utf(raw);
    }
    return IsValidUtf8String(outUtf8);
}

} // namespace

void CNetGame::Packet_CustomRPC(Packet *p) {

    RakNet::BitStream bs((unsigned char *) p->data, p->length, false);
    bs.IgnoreBits(8); // skip packet id

    uint32_t rpcID = 0;
    if (!bs.Read(rpcID)) return;

    switch (rpcID) {
        case 99: {
            FLog("RPC_CHECK_CASH");
            if (!m_pRakClient) return;

            uint8_t bLen = 0, bLen1 = 0;
            uint16_t bVersion = 0;
            char szText[30];
            char szText1[30];

            memset(szText, 0, sizeof(szText));
            memset(szText1, 0, sizeof(szText1));

            if (!bs.Read(bLen) || bLen >= sizeof(szText) - 1)
                return;

            if (bLen > 0 && !bs.Read(&szText[0], bLen))
                return;

            if (!bs.Read(bLen1) || bLen1 >= sizeof(szText1) - 1)
                return;

            if (bLen1 > 0 && !bs.Read(&szText1[0], bLen1))
                return;

            if (!bs.Read(bVersion))
                return;

            RwTexture *pCashTexture = nullptr;
            pCashTexture = (RwTexture *) CUtil::LoadTextureFromDB(szText1, szText);

            int iVersion;
            if (pCashTexture) {
                iVersion = bVersion;
                RwTextureDestroy(pCashTexture);
            } else iVersion = 0;

            RakNet::BitStream bsParams;

            bsParams.Write((uint8_t) 251);
            bsParams.Write((uint32_t) 99);

            bsParams.Write(iVersion);

            if (m_pRakClient) {
                m_pRakClient->Send(&bsParams, SYSTEM_PRIORITY, RELIABLE, 0);
            }

//			bsParams.Write(iVersion);
//			m_pRakClient->RPC(&RPC_CustomHash, &bsParams, HIGH_PRIORITY, RELIABLE, 0, false, UNASSIGNED_NETWORK_ID, NULL);
            break;
        }

        case 215: { // ShowHudNotify(title, text, type: 0=success, 1=info, 2=warn, 3=error)
            if (!pJavaWrapper) break;
            std::string json;
            if (!ReadCustomJsonPayload(bs, json)) break;
            std::string title, text;
            int type = 0;
            JsonGetString(json, "title", title);
            JsonGetString(json, "text", text);
            JsonGetInt(json, "type", type);
            if (type < 0) type = 0;
            if (type > 3) type = 3;
            pJavaWrapper->ShowHudNotify(title.c_str(), text.c_str(), type);
            break;
        }

        case 216: { // ShowHudInteract(keyLabel, text, padKeyId [ePadKeys index], durationMs)
            if (!pJavaWrapper) break;
            std::string json;
            if (!ReadCustomJsonPayload(bs, json)) break;
            std::string keyLabel, text;
            int padKeyId = -1;
            int durationMs = 3000;
            JsonGetString(json, "keyLabel", keyLabel);
            JsonGetString(json, "text", text);
            JsonGetInt(json, "padKeyId", padKeyId);
            JsonGetInt(json, "durationMs", durationMs);
            if (durationMs < 0) durationMs = 0;
            pJavaWrapper->ShowHudInteract(keyLabel.c_str(), text.c_str(), padKeyId, durationMs);
            break;
        }

        case 217: { // SetHudExtras(hunger, fuel, bonusText); fuel == -1 hides fuel row
            if (!pJavaWrapper) break;
            std::string json;
            if (!ReadCustomJsonPayload(bs, json)) break;
            int hunger = -1;
            int fuel = -2; // -2 = unchanged, -1 = hide fuel row, 0..100 = show percentage
            std::string bonusText;
            JsonGetInt(json, "hunger", hunger);
            JsonGetInt(json, "fuel", fuel);
            bool hasBonus = JsonGetString(json, "bonusText", bonusText);
            pJavaWrapper->SetHudExtras(hunger, fuel, hasBonus ? bonusText.c_str() : nullptr);
            break;
        }

        case 220: { // ShowAuthUI (mode: "login" | "reg" | "spawn" | "hide")
            if (!pJavaWrapper) break;
            std::string json;
            if (!ReadCustomJsonPayload(bs, json)) break;
            pJavaWrapper->ShowAuthUI(json.c_str());
            break;
        }

        case 221: { // ShowAuthError shortcut {"error":"..."}
            if (!pJavaWrapper) break;
            std::string json;
            if (!ReadCustomJsonPayload(bs, json)) break;
            std::string error;
            JsonGetString(json, "error", error);
            pJavaWrapper->ShowAuthError(error.c_str());
            break;
        }

        case 241: { // Optional Tablet profile update {"level":7,"xp":17,"xpMax":32,"family":"Marvel Squad"}
            if (!pJavaWrapper) break;
            std::string json;
            if (!ReadCustomJsonPayload(bs, json)) break;
            int level = -1, xp = -1, xpMax = -1;
            std::string family;
            JsonGetInt(json, "level", level);
            JsonGetInt(json, "xp", xp);
            JsonGetInt(json, "xpMax", xpMax);
            bool hasFamily = JsonGetString(json, "family", family);
            pJavaWrapper->UpdateTabletProfile(level, xp, xpMax, hasFamily ? family.c_str() : nullptr);
            break;
        }

        case 242: { // Traffic lights control {"mode":"auto|manual|blink|default","cars1":0..3,"cars2":0..3,"peds":0..3,"cycleMs":26000,"phaseOffsetMs":0,"bright":1.0}
            std::string json;
            if (!ReadCustomJsonPayload(bs, json)) break;
            GraphicsTweaks::SetTrafficLightsFromJson(json);
            break;
        }

        case 243: { // ShowFamilyUI (Green City RP Family system JSON, up to 32 KB)
            if (!pJavaWrapper) break;
            std::string json;
            if (!ReadCustomJsonPayload(bs, json, 32768)) {
                FLog("Packet 251/243: rejected invalid payload");
                break;
            }
            FLog("Packet 251/243: len=%u", static_cast<unsigned>(json.size()));
            pJavaWrapper->ShowFamilyUI(json.c_str());
            break;
        }

        case 245: { // ShowAdminUI (Green City RP Admin/Helper Suite JSON, up to 32 KB)
            if (!pJavaWrapper) break;
            std::string json;
            if (!ReadCustomJsonPayload(bs, json, 32768)) {
                FLog("Packet 251/245: rejected invalid payload");
                break;
            }
            FLog("Packet 251/245: len=%u", static_cast<unsigned>(json.size()));
            pJavaWrapper->ShowAdminUI(json.c_str());
            break;
        }

        case 247: { // ShowEconUI (Green City RP Inv/Donate/GP/Cases/Reward/24-7 JSON, up to 32 KB)
            if (!pJavaWrapper) break;
            std::string json;
            if (!ReadCustomJsonPayload(bs, json, 32768)) {
                FLog("Packet 251/247: rejected invalid payload");
                break;
            }
            FLog("Packet 251/247: len=%u", static_cast<unsigned>(json.size()));
            pJavaWrapper->ShowEconUI(json.c_str());
            break;
        }
    }
}

void CNetGame::SendCustomJsonRPC(uint32_t rpcId, const std::string& jsonUtf8)
{
    if (!m_pRakClient) return;
    if (jsonUtf8.empty() || jsonUtf8.size() > 4096) return;

    RakNet::BitStream bs;
    bs.Write(static_cast<uint8_t>(251));
    bs.Write(rpcId);
    uint16_t len = static_cast<uint16_t>(jsonUtf8.size());
    bs.Write(len);
    bs.Write(jsonUtf8.data(), len);
    m_pRakClient->Send(&bs, HIGH_PRIORITY, RELIABLE_ORDERED, 0);
}

// 0.3.7
void CNetGame::ShutdownForGameModeRestart()
{
	// voice
	SpeakerList::Hide();
	MicroIcon::Hide();
	Network::OnRaknetDisconnect();

	for (PLAYERID playerId = 0; playerId < MAX_PLAYERS; playerId++)
	{
		CRemotePlayer* pRemotePlayer = GetPlayerPool()->GetAt(playerId);
		if (pRemotePlayer) {
			pRemotePlayer->SetTeam(NO_TEAM);
			pRemotePlayer->ResetAllSyncAttributes();
		}
	}

	GetPlayerPool()->GetLocalPlayer()->ResetAllSyncAttributes();
	GetPlayerPool()->GetLocalPlayer()->ToggleSpectating(false);
	GameResetStats();

	if (pAudioStream) { //add new
		pAudioStream->Stop(true);
	}

	SetGameState(GAMESTATE_RESTARTING);
	GetPlayerPool()->DeactivateAll();
	GetPlayerPool()->Process();
	ResetVehiclePool();
	ResetActorPool();
	ResetTextDrawPool();
	ResetGangZonePool();
	Reset3DTextLabelPool();
	ResetPickupPool();
	ResetObjectPool();
	ResetMenuPool();

	m_pNetSet->bDisableInteriorEnterExits = false;
	m_pNetSet->fNameTagDrawDistance = 70.0f;
	m_pNetSet->byteWorldTime_Hour = 12;
	m_pNetSet->byteWorldTime_Minute = 0;
	m_pNetSet->byteWeather = 1;
	m_pNetSet->byteHoldTime = 1;
	m_pNetSet->bNameTagLOS = true;
	m_pNetSet->bUseCJWalk = false;
	pGame->ToggleCJWalk(false);
	m_pNetSet->fGravity = 0.008f;
	m_pNetSet->iDeathDropMoney = 0;

	pGame->m_bCheckpointsEnabled = false;
	pGame->m_bRaceCheckpointsEnabled = false;

	pGame->FindPlayerPed()->m_pPed->SetInterior(0, true);
	pGame->ResetLocalMoney();
	pGame->FindPlayerPed()->SetDead();
	pGame->FindPlayerPed()->SetArmour(0.0f);
	pGame->EnableZoneNames(false);
	m_pNetSet->bZoneNames = false;
	GameResetRadarColors();
	pGame->SetGravity(m_pNetSet->fGravity);
	pGame->SetWantedLevel(0);
	pGame->EnableClock(false);

	// voice
	//SpeakerList::Hide();
	//MicroIcon::Hide();
	//Network::OnRaknetDisconnect();

	if (pUI) pUI->chat()->addInfoMessage("Выполняется перезапуск сервера...");
}

int iVehiclePoolProcessFlag = 0;
void CNetGame::ProcessPools()
{
	if (GetPlayerPool()) {
		GetPlayerPool()->Process();
	}

	if(GetVehiclePool()) {
		GetVehiclePool()->Process();
	}

	if (GetPickupPool()) {
		GetPickupPool()->Process();
	}
}	
// 0.3.7
void CNetGame::ProcessLoadingScreen()
{
	CPlayerPed* pPlayerPed = pGame->FindPlayerPed();
	if (pPlayerPed->IsInVehicle()) {
		pPlayerPed->RemoveFromVehicleAndPutAt(1093.4, -2036.5, 82.710602);
	}
	else {
		pPlayerPed->m_pPed->SetPosn(1133.0504, -2038.4034, 69.099998);
	}

	CCamera::SetPosition(1093.0, -2036.0, 90.0, 0.0, 0.0, 0.0);
	CCamera::LookAtPoint(384.0, -1557.0, 20.0, 2);
	pGame->SetWorldWeather(1);
	pGame->DisplayHUD(false);
}
// 0.3.7
void CNetGame::ProcessConnecting()
{
	if (GetTickCount() - m_dwLastConnectAttempt > 1000/*3000*/)
	{
		//if (pUI) pUI->chat()->addDebugMessage("Connecting to %s:%d...", m_szHostOrIp, m_iPort);
		if (pUI) pUI->chat()->addDebugMessage("{1ED760}[Green City RP]{FFFFFF} Подключение к серверу...");

		m_pRakClient->Connect(m_szHostOrIp, m_iPort, 0, 0, 2);
		
		// voice fix voice not connect when restart
		Network::OnRaknetConnect(m_szHostOrIp, m_iPort);

		m_dwLastConnectAttempt = GetTickCount();
		SetGameState(GAMESTATE_CONNECTING);
	}
}
// 0.3.7
void gen_auth_key(char buf[260], char* auth_in);
void CNetGame::Packet_AuthKey(Packet *pkt)
{
	uint8_t byteAuthLen;
	char szAuth[260], szAuthKey[269];

	RakNet::BitStream bsAuth((unsigned char*)pkt->data, pkt->length, false);

	if (GetGameState() < GAMESTATE_WAIT_CONNECT || GetGameState() > GAMESTATE_AWAIT_JOIN) return;

	bsAuth.IgnoreBits(8);
	bsAuth.Read(byteAuthLen);
	bsAuth.Read(szAuth, byteAuthLen);
	szAuth[byteAuthLen] = '\0';

	gen_auth_key(szAuthKey, szAuth);
	uint8_t byteAuthKeyLen = strlen(szAuthKey);

	RakNet::BitStream bsKey;
	bsKey.Write((uint8_t)ID_AUTH_KEY);
	bsKey.Write(byteAuthKeyLen);
	bsKey.Write(szAuthKey, byteAuthKeyLen);
	m_pRakClient->Send(&bsKey, SYSTEM_PRIORITY, RELIABLE, 0);
}
// 0.3.7
void CNetGame::Packet_ConnectAttemptFailed(Packet *pkt)
{
	if (pUI) pUI->chat()->addDebugMessage("Сервер не отвечает. Повторное подключение...");
	if (pAudioStream) { //add new
		pAudioStream->Stop(true);
	}
	SpeakerList::Hide(); //add new
	MicroIcon::Hide();
	SetGameState(GAMESTATE_WAIT_CONNECT);

	//SpeakerList::Hide();
	//MicroIcon::Hide();
}
// 0.3.7
void CNetGame::Packet_NoFreeIncomingConnections(Packet *pkt)
{
	if(pUI) pUI->chat()->addDebugMessage("Сервер заполнен. Повторное подключение...");
	SpeakerList::Hide(); //addnew
	MicroIcon::Hide();
	SetGameState(GAMESTATE_WAIT_CONNECT);

	//SpeakerList::Hide();
	//MicroIcon::Hide();
}
// 0.3.7
void CNetGame::Packet_DisconnectionNotification(Packet *pkt)
{
	if (pUI) pUI->chat()->addDebugMessage("Соединение с сервером закрыто.");
	if (pAudioStream) {
		pAudioStream->Stop(true);
	}
	m_pRakClient->Disconnect(2000);

	SpeakerList::Hide();
	MicroIcon::Hide();
}
// 0.3.7
void CNetGame::Packet_ConnectionSucceeded(Packet *pkt)
{
	RakNet::BitStream bsSuccAuth(pkt->data, pkt->length, true);
	PLAYERID MyPlayerID;
	unsigned int uiChallenge;
	int iVersion = 4057;
	uint8_t byteMod = 1;

	bsSuccAuth.IgnoreBits(8);	// packetId
	bsSuccAuth.IgnoreBits(32);	// binaryAddress
	bsSuccAuth.IgnoreBits(16);	// port

	bsSuccAuth.Read(MyPlayerID);
	bsSuccAuth.Read(uiChallenge);
	uiChallenge ^= iVersion;

	if (pUI) pUI->chat()->addDebugMessage("Соединение установлено. Вход в игру...");

	SetGameState(GAMESTATE_AWAIT_JOIN);
	if (pJavaWrapper) pJavaWrapper->UpdateLoadingScreen(94, "Вход в игру");

	uint8_t byteNameLen = strlen(GetPlayerPool()->GetLocalPlayerName());
	uint8_t byteAuthBSLen = strlen(AUTH_BS);
	uint8_t byteClientVerLen = strlen(SAMP_VERSION);
    if(pSettings)
        byteClientVerLen = strlen(pSettings->Get().szVersion);


	RakNet::BitStream bsSend;
	bsSend.Write(iVersion);
	bsSend.Write(byteMod);
	bsSend.Write(byteNameLen);
	bsSend.Write(GetPlayerPool()->GetLocalPlayerName(), byteNameLen);
	bsSend.Write(uiChallenge);
	bsSend.Write(byteAuthBSLen);
	bsSend.Write(AUTH_BS, byteAuthBSLen);
	bsSend.Write(byteClientVerLen);
	//bsSend.Write(SAMP_VERSION, byteClientVerLen);
    if(pSettings)
        bsSend.Write(pSettings->Get().szVersion, byteClientVerLen);
    else
        bsSend.Write(SAMP_VERSION, byteClientVerLen);

	Network::OnRaknetRpc(RPC_ClientJoin, bsSend);

	m_pRakClient->RPC(&RPC_ClientJoin, &bsSend, HIGH_PRIORITY, RELIABLE, 0, false, UNASSIGNED_NETWORK_ID, nullptr);

	// voice
	SpeakerList::Hide();
	MicroIcon::Hide();
}
// 0.3.7
void CNetGame::Packet_FailedInitializeEncription(Packet *pkt)
{
	if (pUI) pUI->chat()->addDebugMessage("Ошибка защиты соединения. Перезапустите клиент.");
}
// 0.3.7
void CNetGame::Packet_ConnectionBanned(Packet *pkt)
{
	if (pUI) pUI->chat()->addDebugMessage("{F45D61}Вы заблокированы на этом сервере.");
}
// 0.3.7
void CNetGame::Packet_InvalidPassword(Packet *pkt)
{
	if (pUI) pUI->chat()->addDebugMessage("{F45D61}Неверный пароль сервера.");
	m_pRakClient->Disconnect(0);
}
// 0.3.7
void CNetGame::Packet_ConnectionLost(Packet *pkt)
{
	if (m_pRakClient) {
		m_pRakClient->Disconnect(0);
	}

	if (pUI) pUI->chat()->addDebugMessage("Соединение потеряно. Переподключение...");
	ShutdownForGameModeRestart();

	CPlayerPool *pPlayerPool = GetPlayerPool();
	if (pPlayerPool) {
		for (PLAYERID playerId = 0; playerId < MAX_PLAYERS; playerId++) {
			if (pPlayerPool->GetSlotState(playerId) == true) {
				pPlayerPool->Delete(playerId, 0);
			}
		}
	}

	if (pAudioStream) {
		pAudioStream->Stop(true);
	}

	SetGameState(GAMESTATE_WAIT_CONNECT);

	SpeakerList::Hide();
	MicroIcon::Hide();
}
// 0.3.7
void CNetGame::Packet_PlayerSync(Packet *pkt)
{
	RakNet::BitStream bsData(pkt->data, pkt->length, false);
	ONFOOT_SYNC_DATA ofSync;
	uint32_t dwTime = 0;
	uint8_t bytePacketId;
	PLAYERID playerId;

	bool bHasLR, bHasUD;

	if (GetGameState() != GAMESTATE_CONNECTED) return;

	memset(&ofSync, 0, sizeof(ONFOOT_SYNC_DATA));

	bsData.Read(bytePacketId);
	bsData.Read(playerId);

	bsData.Read(bHasLR);
	if (bHasLR) {
		bsData.Read(ofSync.lrAnalog);
	}

	bsData.Read(bHasUD);
	if (bHasUD) {
		bsData.Read(ofSync.udAnalog);
	}

	bsData.Read(ofSync.wKeys);
	bsData.Read((char*)&ofSync.vecPos, sizeof(CVector));
	float w, x, y, z;
	bsData.ReadNormQuat(w, x, y, z);
	ofSync.quat.Set(x, y, z, w);

	uint8_t byteHealthArmour;
	uint8_t byteArmTemp = 0, byteHlTemp = 0;
	
	bsData.Read(byteHealthArmour);
	byteArmTemp = (byteHealthArmour & 0x0F);
	byteHlTemp = (byteHealthArmour >> 4);

	if (byteArmTemp == 0xF) ofSync.byteArmour = 100;
	else if (byteArmTemp == 0) ofSync.byteArmour = 0;
	else ofSync.byteArmour = byteArmTemp * 7;

	if (byteHlTemp == 0xF) ofSync.byteHealth = 100;
	else if (byteHlTemp == 0) ofSync.byteHealth = 0;
	else ofSync.byteHealth = byteHlTemp * 7;

	uint8_t byteCurrentWeapon = 0;
	bsData.Read(byteCurrentWeapon);
	ofSync.byteCurrentWeapon ^= (byteCurrentWeapon ^ ofSync.byteCurrentWeapon) & 0x3F;

	bsData.Read(ofSync.byteSpecialAction);
	bsData.ReadVector(ofSync.vecMoveSpeed.x, ofSync.vecMoveSpeed.y, ofSync.vecMoveSpeed.z);

	bool bHasVehicleSurfingInfo;
	bsData.Read(bHasVehicleSurfingInfo);
	if (bHasVehicleSurfingInfo)
	{
		bsData.Read(ofSync.wSurfID);
		bsData.Read(ofSync.vecSurfOffsets.x);
		bsData.Read(ofSync.vecSurfOffsets.y);
		bsData.Read(ofSync.vecSurfOffsets.z);
	}
	else
		ofSync.wSurfID = INVALID_VEHICLE_ID;

	bool bHasAnimation;
	bsData.Read(bHasAnimation);
	if (bHasAnimation) {
		bsData.Read(ofSync.dwAnimation);
	}
	else {
		ofSync.dwAnimation = 0x80000000;
	}

	CRemotePlayer *pRemotePlayer = GetPlayerPool()->GetAt(playerId);
	if (pRemotePlayer) {
		pRemotePlayer->StoreOnFootFullSyncData(&ofSync, 0);
	}
}
// 0.3.7
void CNetGame::Packet_VehicleSync(Packet* pkt)
{
	RakNet::BitStream bsData(pkt->data, pkt->length, false);
	uint32_t dwTime = 0;
	uint8_t bytePacketId;
	INCAR_SYNC_DATA icSync;
	PLAYERID PlayerID;

	if (GetGameState() != GAMESTATE_CONNECTED) return;

	memset(&icSync, 0, sizeof(INCAR_SYNC_DATA));

	bsData.Read(bytePacketId);
	bsData.Read(PlayerID);
	bsData.Read(icSync.VehicleID);
	bsData.Read(icSync.lrAnalog);
	bsData.Read(icSync.udAnalog);
	bsData.Read(icSync.wKeys);

	float w, x, y, z;
	bsData.ReadNormQuat(w, x, y, z);
	icSync.quat.Set(x, y, z, w);
	
	bsData.Read((char*)& icSync.vecPos, sizeof(CVector));
	bsData.ReadVector(icSync.vecMoveSpeed.x, icSync.vecMoveSpeed.y, icSync.vecMoveSpeed.z);

	// car health
	uint16_t wTempVehicleHealth;
	bsData.Read(wTempVehicleHealth);
	icSync.fCarHealth = (float)wTempVehicleHealth;

	// health/armour
	uint8_t byteHealthArmour;
	uint8_t byteArmTemp = 0, byteHlTemp = 0;

	bsData.Read(byteHealthArmour);
	byteArmTemp = (byteHealthArmour & 0x0F);
	byteHlTemp = (byteHealthArmour >> 4);

	if (byteArmTemp == 0xF) icSync.bytePlayerArmour = 100;
	else if (byteArmTemp == 0) icSync.bytePlayerArmour = 0;
	else icSync.bytePlayerArmour = byteArmTemp * 7;

	if (byteHlTemp == 0xF) icSync.bytePlayerHealth = 100;
	else if (byteHlTemp == 0) icSync.bytePlayerHealth = 0;
	else icSync.bytePlayerHealth = byteHlTemp * 7;

	// current weapon
	uint8_t byteTempWeapon;
	bsData.Read(byteTempWeapon);
	icSync.byteCurrentWeapon ^= (byteTempWeapon ^ icSync.byteCurrentWeapon) & 0x3F;

	bool bCheck;

	// siren
	bsData.Read(bCheck);
	if (bCheck) icSync.byteSirenOn = 1;
	// landinggear
	bsData.Read(bCheck);
	if (bCheck) icSync.byteLandingGearState = 1;
	// train speed
	bsData.Read(bCheck);
	if (bCheck) bsData.Read(icSync.fTrainSpeed);
	// triler id
	bsData.Read(bCheck);
	if (bCheck) bsData.Read(icSync.TrailerID);

	CRemotePlayer* pRemotePlayer = GetPlayerPool()->GetAt(PlayerID);
	if (pRemotePlayer) {
		pRemotePlayer->StoreInCarFullSyncData(&icSync, 0);
	}
}
// 0.3.7
void CNetGame::Packet_AimSync(Packet* pkt)
{
	RakNet::BitStream bsData(pkt->data, pkt->length, false);
	
	uint8_t bytePacketId;
	PLAYERID PlayerId;
	AIM_SYNC_DATA aimSync;
	bsData.Read(bytePacketId);
	bsData.Read(PlayerId);
	bsData.Read((char*)& aimSync, sizeof(AIM_SYNC_DATA));

	CRemotePlayer* pPlayer = m_pPools->pPlayerPool->GetAt(PlayerId);
	if (pPlayer)
		pPlayer->StoreAimFullSyncData(&aimSync);
}
// 0.3.7
void CNetGame::Packet_BulletSync(Packet* pkt)
{
	RakNet::BitStream bsData(pkt->data, pkt->length, false);

	if (GetGameState() != GAMESTATE_CONNECTED) return;

	BULLET_SYNC_DATA btSync;
	uint8_t bytePacketId = 0;
	PLAYERID PlayerID = 0;

	bsData.Read(bytePacketId);
	bsData.Read(PlayerID);
	bsData.Read((char*)&btSync, sizeof(BULLET_SYNC_DATA));

	CPlayerPool* pPlayerPool = GetPlayerPool();
	CRemotePlayer* pRemotePlayer = pPlayerPool->GetAt(PlayerID);
	if (pRemotePlayer)
		pRemotePlayer->StoreBulletFullSyncData(&btSync);

}
// 0.3.7
void CNetGame::Packet_PassengerSync(Packet* pkt)
{
	RakNet::BitStream bsData(pkt->data, pkt->length, false);

	if (GetGameState() == GAMESTATE_CONNECTED)
	{
		uint8_t bytePacketId;
		PLAYERID PlayerID;
		PASSENGER_SYNC_DATA psSync;

		bsData.Read(bytePacketId);
		bsData.Read(PlayerID);
		bsData.Read((char*)& psSync, sizeof(PASSENGER_SYNC_DATA));

		CRemotePlayer* pRemotePlayer = GetPlayerPool()->GetAt(PlayerID);
		if (pRemotePlayer) {
			pRemotePlayer->StorePassengerFullSyncData(&psSync);
		}
	}
}

// 0.3.7
void CNetGame::Packet_MarkerSync(Packet *pkt)
{
	if(m_iGameState != GAMESTATE_CONNECTED) return;
	if(!pkt || !pkt->data || pkt->length < 1 + sizeof(int)) return;

	CPlayerPool *pPool = GetPlayerPool();
	if(!pPool) return;

	uint8_t bytePacketId = 0;
	int iNumberOfPlayers = 0;
	PLAYERID playerId = 0;
	bool bIsPlayerActive = false;
	short sPos[3]{};

	RakNet::BitStream bsMarkersSync((unsigned char *)pkt->data, pkt->length, false);
	if(!bsMarkersSync.Read(bytePacketId) || !bsMarkersSync.Read(iNumberOfPlayers)) return;
	if(iNumberOfPlayers <= 0 || iNumberOfPlayers > MAX_PLAYERS) return;

	for(int i = 0; i < iNumberOfPlayers; i++)
	{
		if(bsMarkersSync.GetNumberOfUnreadBits() < (sizeof(PLAYERID) * 8u + 1u)) break;
		if(!bsMarkersSync.Read(playerId) || !bsMarkersSync.ReadCompressed(bIsPlayerActive)) break;

		if(bIsPlayerActive)
		{
			if(bsMarkersSync.GetNumberOfUnreadBits() < (sizeof(sPos) * 8u)) break;
			if(!bsMarkersSync.Read(sPos[0]) || !bsMarkersSync.Read(sPos[1]) || !bsMarkersSync.Read(sPos[2])) break;
		}

		if(playerId < MAX_PLAYERS && pPool->GetSlotState(playerId))
		{
			CRemotePlayer *pPlayer = pPool->GetAt(playerId);
			if(pPlayer)
			{
				if(bIsPlayerActive)
					pPlayer->ShowGlobalMarker(sPos[0], sPos[1], sPos[2]);
				else
					pPlayer->HideGlobalMarker();
			}
		}
	}
}

/*
void CNetGame::Packet_VoiceChannelOpenReply(Packet* pkt)
{
	FLog("Packet_VoiceChannelOpenReply");

	if (!pVoice || !GetGameState() == GAMESTATE_CONNECTED) return;

	GetPlayerPool()->GetLocalPlayer()->VoiceChannelAccept();
}*/

/*
void CNetGame::Packet_VoiceData(Packet* pkt)
{
	if (!pVoice || !GetGameState() == GAMESTATE_CONNECTED) return;

	PLAYERID playerId;
	int size;
	unsigned char data[MAX_VOICE_PACKET_SIZE];
	RakNet::BitStream bsData(pkt->data, pkt->length, false);
	bsData.IgnoreBits(8);
	bsData.Read(playerId);
	bsData.Read(size);
	bsData.Read((char*)data, size);

	if (GetPlayerPool()->GetSlotState(playerId)) {
		pVoice->Push(playerId, data, size);
	}
}*/

// 0.3.7
void CNetGame::UpdatePlayerScoresAndPings()
{
	static uint32_t dwLastUpdateTick = 0;

	if (GetTickCount() - dwLastUpdateTick > 3000) {
		dwLastUpdateTick = GetTickCount();

		RakNet::BitStream bsSend;
		m_pRakClient->RPC(&RPC_UpdateScoresPingsIPs, &bsSend, HIGH_PRIORITY, RELIABLE, 0, false, UNASSIGNED_NETWORK_ID, nullptr);
	}
}

void CNetGame::SendDialogResponse(uint16_t wDialogID, uint8_t byteButtonID, uint16_t wListBoxItem, const char* szInput)
{
	if (GetGameState() != GAMESTATE_CONNECTED || !m_pRakClient) return;

	const char* safeInput = szInput ? szInput : "";
	uint8_t length = static_cast<uint8_t>(strlen(safeInput));

	RakNet::BitStream bsSend;
	bsSend.Write(wDialogID);
	bsSend.Write(byteButtonID);
	bsSend.Write(wListBoxItem);
	bsSend.Write(length);
	bsSend.Write(safeInput, length);
	m_pRakClient->RPC(&RPC_DialogResponse, &bsSend, HIGH_PRIORITY, RELIABLE_ORDERED, 0, false, UNASSIGNED_NETWORK_ID, nullptr);
}

void CNetGame::SendChatMessage(const char* szMsg)
{
	if (GetGameState() != GAMESTATE_CONNECTED) return;

	RakNet::BitStream bsSend;
	uint8_t byteTextLen = strlen(szMsg);

	bsSend.Write(byteTextLen);
	bsSend.Write(szMsg, byteTextLen);

	m_pRakClient->RPC(&RPC_Chat, &bsSend, HIGH_PRIORITY, RELIABLE, 0, false, UNASSIGNED_NETWORK_ID, NULL);
}

void CNetGame::SendChatCommand(const char* szCommand)
{
	if (GetGameState() != GAMESTATE_CONNECTED) return;

	RakNet::BitStream bsParams;
	int iStrlen = strlen(szCommand);

	bsParams.Write(iStrlen);
	bsParams.Write(szCommand, iStrlen);
	m_pRakClient->RPC(&RPC_ServerCommand, &bsParams, HIGH_PRIORITY, RELIABLE, 0, false, UNASSIGNED_NETWORK_ID, NULL);
}
// 0.3.7
void CNetGame::SetMapIcon(uint8_t byteIconID, float fPosX, float fPosY, float fPosZ, uint8_t byteType, uint32_t dwColor, uint8_t byteStyle)
{
	if (byteIconID >= MAX_MAP_ICONS) return;
	if (m_dwMapIcon[byteIconID] != 0) {
		DisableMapIcon(byteIconID);
	}

	m_dwMapIcon[byteIconID] = pGame->CreateRadarMarkerIcon(byteType, fPosX, fPosY, fPosZ, dwColor, byteStyle);
	m_MapIconInfo[byteIconID].active = true;
	m_MapIconInfo[byteIconID].x = fPosX;
	m_MapIconInfo[byteIconID].y = fPosY;
	m_MapIconInfo[byteIconID].z = fPosZ;
	m_MapIconInfo[byteIconID].type = byteType;
	m_MapIconInfo[byteIconID].color = dwColor;
	m_MapIconInfo[byteIconID].style = byteStyle;
}
// 0.3.7
void CNetGame::DisableMapIcon(uint8_t byteIconID)
{
	if (byteIconID >= MAX_MAP_ICONS) return;
	if (m_dwMapIcon[byteIconID]) {
		ScriptCommand(&disable_marker, m_dwMapIcon[byteIconID]);
		m_dwMapIcon[byteIconID] = 0;
	}
	m_MapIconInfo[byteIconID].active = false;
}
// 0.3.7
void CNetGame::ResetVehiclePool()
{
	if (m_pPools->pVehiclePool) {
		delete m_pPools->pVehiclePool;
	}

	m_pPools->pVehiclePool = new CVehiclePool();
}
// 0.3.7
void CNetGame::ResetActorPool()
{
	if (m_pPools->pActorPool) {
		delete m_pPools->pActorPool;
	}

	m_pPools->pActorPool = new CActorPool();
}
// 0.3.7
void CNetGame::ResetTextDrawPool()
{
	if (m_pPools->pTextDrawPool) {
		delete m_pPools->pTextDrawPool;
	}

	m_pPools->pTextDrawPool = new CTextDrawPool();
}
// 0.3.7
void CNetGame::ResetGangZonePool()
{
	if (m_pPools->pGangZonePool) {
		delete m_pPools->pGangZonePool;
	}

	m_pPools->pGangZonePool = new CGangZonePool();
}
// 0.3.7
void CNetGame::Reset3DTextLabelPool()
{
	if (m_pPools->pTextLabelPool) {
		delete m_pPools->pTextLabelPool;
	}

	m_pPools->pTextLabelPool = new C3DTextLabelPool();
}
// 0.3.7
void CNetGame::ResetMapIcons()
{
	for (int i = 0; i < MAX_MAP_ICONS; i++)
	{
		if (m_dwMapIcon[i]) {
			ScriptCommand(&disable_marker, m_dwMapIcon[i]);
			m_dwMapIcon[i] = 0;
		}
		m_MapIconInfo[i].active = false;
	}
}
// 0.3.7
void CNetGame::ResetPickupPool()
{
	if (m_pPools->pPickupPool) {
		delete m_pPools->pPickupPool;
	}

	m_pPools->pPickupPool = new CPickupPool();
}
// 0.3.7
void CNetGame::ResetObjectPool()
{
	if (m_pPools->pObjectPool) {
		delete m_pPools->pObjectPool;
	}

	m_pPools->pObjectPool = new CObjectPool();
}
// 0.3.7
void CNetGame::ResetMenuPool()
{
	if (m_pPools->pMenuPool) {
		delete m_pPools->pMenuPool;
	}

	m_pPools->pMenuPool = new CMenuPool();
}
// 0.3.7
void CNetGame::InitGameLogic()
{
	if (m_pNetSet->bManualVehicleEngineAndLight) {
		//InstallVehicleEngineLightPatches();
	}

	m_pNetSet->fWorldBounds[0] = 20000.0f;
	m_pNetSet->fWorldBounds[1] = -20000.0f;
	m_pNetSet->fWorldBounds[2] = 20000.0f;
	m_pNetSet->fWorldBounds[3] = -20000.0f;
}

void CNetGame::SendPrevClass()
{
	CPlayerPool* pPlayerPool = GetPlayerPool();
	if (pPlayerPool)
	{
		pPlayerPool->GetLocalPlayer()->SendPrevClass();
	}
}

void CNetGame::SendSpawn()
{
	CPlayerPool* pPlayerPool = GetPlayerPool();
	if (pPlayerPool)
	{
		pPlayerPool->GetLocalPlayer()->SendSpawn();
	}
}

void CNetGame::SendNextClass()
{
	CPlayerPool* pPlayerPool = GetPlayerPool();
	if (pPlayerPool)
	{
		pPlayerPool->GetLocalPlayer()->SendNextClass();
	}
}

void CNetGame::Packet_TrailerSync(Packet *pkt)
{
	if(GetGameState() != GAMESTATE_CONNECTED) return;
	
	uint8_t bytePacketId;
	PLAYERID playerId;

	TRAILER_SYNC_DATA trSync;
	memset(&trSync, 0, sizeof(TRAILER_SYNC_DATA));

	RakNet::BitStream bsTrailerSync((unsigned char *)pkt->data, pkt->length, false);
	bsTrailerSync.Read(bytePacketId);
	bsTrailerSync.Read(playerId);
	bsTrailerSync.Read((char*)&trSync, sizeof(TRAILER_SYNC_DATA));

	if(GetPlayerPool()) 
	{
		CRemotePlayer *pPlayer = GetPlayerPool()->GetAt(playerId);
		if(pPlayer)
			pPlayer->StoreTrailerFullSyncData(&trSync);
	}
}

void CNetGame::Packet_UnoccupiedSync(Packet *pkt)
{
	if(m_iGameState != GAMESTATE_CONNECTED) return;

	uint8_t bytePacketId;
	PLAYERID playerId;

	UNOCCUPIED_SYNC_DATA unocSync;
	memset(&unocSync, 0, sizeof(UNOCCUPIED_SYNC_DATA));

	RakNet::BitStream bsUnocSync((unsigned char *)pkt->data, pkt->length, false);
	bsUnocSync.Read(bytePacketId);
	bsUnocSync.Read(playerId);
	bsUnocSync.Read((char*)&unocSync,sizeof(UNOCCUPIED_SYNC_DATA));

	if(GetPlayerPool())
	{
		CRemotePlayer *pPlayer = GetPlayerPool()->GetAt(playerId);
		if(pPlayer)
			pPlayer->StoreUnoccupiedSyncData(&unocSync);
	}
}