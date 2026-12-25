#include "../gui.h"
#include "../../main.h"
#include "../../game/game.h"
#include "../../net/netgame.h"
#include <algorithm>
#include <cmath>
#include "../settings.h"
#include "java/jniutil.h"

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

	addMessage(std::string(tmp_buf), ImColor(0x00, 0xc8, 0xc8));
}

void Chat::addDebugMessage(const std::string& format, ...)
{
	char tmp_buf[512];

	va_list args;
	va_start(args, format);
	vsnprintf(tmp_buf, sizeof(tmp_buf), format.c_str(), args);
	va_end(args);

	addMessage(std::string(tmp_buf), ImColor(0xbe, 0xbe, 0xbe));
}

void Chat::addClientMessage(const std::string& message, const ImColor& color)
{
	addMessage(message, color);
}

void Chat::addMessage(const std::string& message, const ImColor& color)
{
	if (this->itemsCount() > UISettings::chatMaxMessages())
	{
		this->removeItem(0);
	}

	MessageItem* item = new MessageItem(message, color);
	this->addItem(item);
	/*if(!active())*/ this->setScrollY(1.0f);
}

void Chat::addPlayerMessage(const std::string& message, const std::string& nick, const ImColor& nick_color)
{
	if (this->itemsCount() > UISettings::chatMaxMessages())
	{
		this->removeItem(0);
	}

	PlayerMessageItem* item = new PlayerMessageItem(message, nick, nick_color);
	this->addItem(item);
	/*if(!active())*/ this->setScrollY(1.0f);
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
			ImVec2 display = ImGui::GetIO().DisplaySize;
			// Reserve space for top-right HUD card (218dp + 14dp marginEnd + 20dp gap = 252dp)
			float dpScale = std::max(1.5f, display.y / 390.0f);
			float maxRight = display.x > 0.0f ? (display.x - 252.0f * dpScale) : (p.x + this->width() + padX);
			float boxRight = std::min(p.x + this->width() + padX, std::max(p.x + 120.0f, maxRight));
			renderer->drawRect(
				ImVec2(p.x - padX, p.y - padY),
				ImVec2(boxRight, p.y + contentH + padY),
				ImColor(10, 14, 18, 72),
				true,
				1.0f,
				9.0f
			);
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