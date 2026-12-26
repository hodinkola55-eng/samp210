#include "../gui.h"
#include "../../main.h"
#include "../../game/game.h"
#include "../../net/netgame.h"
#include <algorithm>
#include <cmath>
#include <cstdio>
#include <vector>
#include "../settings.h"
#include "java/jniutil.h"

namespace {
bool isHexDigitChar(char c)
{
	return (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
}

bool isColorTagAt(const std::string& s, size_t i)
{
	if (i + 7 >= s.size() || s[i] != '{' || s[i + 7] != '}')
		return false;
	for (size_t k = 1; k <= 6; ++k)
	{
		if (!isHexDigitChar(s[i + k]))
			return false;
	}
	return true;
}

size_t utf8CharLen(unsigned char lead)
{
	if ((lead & 0x80) == 0) return 1;
	if ((lead & 0xE0) == 0xC0) return 2;
	if ((lead & 0xF0) == 0xE0) return 3;
	if ((lead & 0xF8) == 0xF0) return 4;
	return 1;
}

float calcChunkWidth(const char* begin, const char* end, float fontSize)
{
	if (!begin || begin >= end) return 0.0f;
	if (!ImGui::GetIO().Fonts || ImGui::GetIO().Fonts->Fonts.Size <= 0)
		return static_cast<float>(end - begin) * (fontSize * 0.55f);
	ImFont* font = ImGui::GetIO().Fonts->Fonts[0];
	if (!font) return static_cast<float>(end - begin) * (fontSize * 0.55f);
	return font->CalcTextSizeA(fontSize, FLT_MAX, 0.0f, begin, end).x;
}

std::vector<std::string> wrapColoredChatText(const std::string& input, float maxWidth, float fontSize)
{
	std::vector<std::string> lines;
	if (input.empty()) return lines;
	if (maxWidth < 80.0f)
	{
		lines.push_back(input);
		return lines;
	}

	std::string cur;
	std::string activeTag;
	float curW = 0.0f;
	size_t lastBreakPos = std::string::npos;
	float lastBreakW = 0.0f;
	std::string lastBreakTag;

	size_t i = 0;
	while (i < input.size())
	{
		if (input[i] == '\r')
		{
			++i;
			continue;
		}
		if (input[i] == '\n')
		{
			lines.push_back(cur);
			cur = activeTag;
			curW = 0.0f;
			lastBreakPos = std::string::npos;
			lastBreakW = 0.0f;
			lastBreakTag = activeTag;
			++i;
			continue;
		}
		if (isColorTagAt(input, i))
		{
			std::string tag = input.substr(i, 8);
			cur.append(tag);
			activeTag = tag;
			i += 8;
			continue;
		}

		size_t step = utf8CharLen(static_cast<unsigned char>(input[i]));
		if (i + step > input.size()) step = input.size() - i;
		const char* chPtr = input.c_str() + i;
		float chW = calcChunkWidth(chPtr, chPtr + step, fontSize);

		if (curW > 0.0f && curW + chW > maxWidth)
		{
			if (lastBreakPos != std::string::npos && lastBreakPos > 0)
			{
				std::string head = cur.substr(0, lastBreakPos);
				std::string tail = cur.substr(lastBreakPos);
				while (!head.empty() && head.back() == ' ') head.pop_back();
				lines.push_back(head);
				while (!tail.empty() && tail.front() == ' ') tail.erase(tail.begin());
				cur = lastBreakTag + tail;
				curW = 0.0f;
				size_t p = 0;
				while (p < tail.size())
				{
					if (isColorTagAt(tail, p)) { p += 8; continue; }
					size_t cs = utf8CharLen(static_cast<unsigned char>(tail[p]));
					if (p + cs > tail.size()) cs = tail.size() - p;
					curW += calcChunkWidth(tail.c_str() + p, tail.c_str() + p + cs, fontSize);
					p += cs;
				}
			}
			else
			{
				lines.push_back(cur);
				cur = activeTag;
				curW = 0.0f;
			}
			lastBreakPos = std::string::npos;
			lastBreakW = 0.0f;
			lastBreakTag = activeTag;
		}

		if (input[i] == ' ' && curW > 0.0f)
		{
			lastBreakPos = cur.size();
			lastBreakW = curW;
			lastBreakTag = activeTag;
		}

		cur.append(input, i, step);
		curW += chW;
		i += step;
	}

	if (!cur.empty())
		lines.push_back(cur);
	return lines;
}

std::string imColorToHexTag(const ImColor& col)
{
	int r = std::clamp(static_cast<int>(col.Value.x * 255.0f + 0.5f), 0, 255);
	int g = std::clamp(static_cast<int>(col.Value.y * 255.0f + 0.5f), 0, 255);
	int b = std::clamp(static_cast<int>(col.Value.z * 255.0f + 0.5f), 0, 255);
	char buf[10];
	snprintf(buf, sizeof(buf), "{%02X%02X%02X}", r, g, b);
	return std::string(buf);
}

float calcSafeChatRight(const ImVec2& absPos, float chatWidth, float padX)
{
	ImVec2 display = ImGui::GetIO().DisplaySize;
	// Reserve space for top-right HUD card (218dp + 14dp marginEnd + 20dp gap = 252dp)
	float dpScale = std::max(1.5f, display.y / 390.0f);
	float maxRight = display.x > 0.0f ? (display.x - 252.0f * dpScale) : (absPos.x + chatWidth + padX);
	return std::min(absPos.x + chatWidth + padX, std::max(absPos.x + 120.0f, maxRight));
}
} // namespace

extern UI* pUI;
extern CGame* pGame;
extern CNetGame* pNetGame;
extern CSettings* pSettings;
extern CJavaWrapper *pJavaWrapper;

Chat::Chat()
	: ListBox()
{

}

void Chat::addChatMessage(const std::string& message, const std::string& nick, const ImColor& nick_color)
{
	addPlayerMessage(message, nick, nick_color);
}

void Chat::addInfoMessage(const std::string& format, ...)
{
	char tmp_buf[512];

	va_list args;
	va_start(args, format);
	vsnprintf(tmp_buf, sizeof(tmp_buf), format.c_str(), args);
	va_end(args);

	addMessage(std::string(tmp_buf), ImColor(0x1E, 0xD7, 0x60));
}

void Chat::addDebugMessage(const std::string& format, ...)
{
	char tmp_buf[512];

	va_list args;
	va_start(args, format);
	vsnprintf(tmp_buf, sizeof(tmp_buf), format.c_str(), args);
	va_end(args);

	addMessage(std::string(tmp_buf), ImColor(0xC8, 0xD2, 0xDA));
}

void Chat::addClientMessage(const std::string& message, const ImColor& color)
{
	addMessage(message, color);
}

void Chat::addMessage(const std::string& message, const ImColor& color)
{
	float padX = 6.0f;
	float boxRight = calcSafeChatRight(this->absolutePosition(), this->width(), padX);
	float wrapW = std::max(110.0f, boxRight - this->absolutePosition().x - 12.0f);
	float fontSize = UISettings::fontSize() / 2.0f;

	std::vector<std::string> wrapped = wrapColoredChatText(message, wrapW, fontSize);
	if (wrapped.empty()) wrapped.push_back(message);

	for (const std::string& line : wrapped)
	{
		while (this->itemsCount() >= UISettings::chatMaxMessages())
		{
			this->removeItem(0);
		}
		MessageItem* item = new MessageItem(line, color);
		this->addItem(item);
	}
	/*if(!active())*/ this->setScrollY(1.0f);
}

void Chat::addPlayerMessage(const std::string& message, const std::string& nick, const ImColor& nick_color)
{
	std::string combined = imColorToHexTag(nick_color) + nick + "{FFFFFF}: " + message;
	addMessage(combined, ImColor(1.0f, 1.0f, 1.0f));
}

void Chat::draw(ImGuiRenderer* renderer)
{
	int count = this->itemsCount();
	if (count > 0 && renderer)
	{
		float itemH = this->itemSize().y;
		if (itemH < 1.0f) itemH = 16.0f;
		float contentH = std::min(static_cast<float>(count) * itemH, this->height());
		if (contentH > 1.0f)
		{
			ImVec2 p = this->absolutePosition();
			float padX = 6.0f;
			float padY = 4.0f;
			float boxRight = calcSafeChatRight(p, this->width(), padX);
			renderer->drawRect(
				ImVec2(p.x - padX, p.y - padY),
				ImVec2(boxRight, p.y + contentH + padY),
				ImColor(10, 14, 18, 88),
				true,
				1.0f,
				9.0f
			);
			renderer->pushClipRect(
				ImVec2(p.x - padX + 2.0f, p.y - padY),
				ImVec2(boxRight - 3.0f, p.y + contentH + padY),
				true
			);
			ListBox::draw(renderer);
			renderer->popClipRect();
			return;
		}
	}
	ListBox::draw(renderer);
}

void Chat::activateEvent(bool active)
{
	if (active)
	{
		this->setScrollable(true);
	}
	else
	{
		this->setScrollable(false);
	}
}

void Chat::touchPushEvent()
{
	m_dragDist = 0.0f;
	this->setScrollable(true);
}

void Chat::touchMoveEvent(const ImVec2& delta)
{
	m_dragDist += fabsf(delta.x) + fabsf(delta.y);
	ListBox::touchMoveEvent(delta);
}

void Chat::touchPopEvent()
{
	if (pUI->playertablist()->visible()) return;
	// Open chat keyboard on direct tap anywhere in the chat area, ignore scroll swipes
	if (m_dragDist < 22.0f)
	{
		pUI->keyboard()->show(this);
	}
}

void Chat::keyboardEvent(const std::string& input)
{
	if (input.length() > 0 && pNetGame)
	{
		if (input[0] == '/') pNetGame->SendChatCommand(input.c_str());
		else pNetGame->SendChatMessage(input.c_str());
	}
}