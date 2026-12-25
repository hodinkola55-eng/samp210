# Green City RP — Family System API (`samp210`)

Полная документация протокола между игровым сервером (Pawn / RakNet) и нативным клиентом `samp210` для системы семей (`FamilyOverlayManager`).

> **Важно**: в клиенте **нет** захардкоженных названий семей (`"Lacostiki"` и т.п.) и сленговых рангов (`"ZaMkA"` и т.п.).
> - Если игрок без семьи — сервер открывает экран **«Создать семью»** (`mode: "create"`).
> - Стоковые названия рангов: **`Ранг 1` .. `Ранг 6`**.
> - Названия **семьи**, **рангов**, **авторов/текстов объявлений** поддерживают цветовые коды **`{RRGGBB}`** (например: `{1ED760}Green {FFFFFF}Squad`, `{38BDF8}Заместитель`).
> - В планшете (`rpcId = 241`, поле `family`) коды `{RRGGBB}` также автоматически рендерятся цветом без «утечки» цвета на текст `· ID ...`.

---

## 1. Общий формат пакета (Packet ID `251`)

Все пакеты системы семей идут поверх **Packet `251`**:

```text
[uint8  packetId = 251]
[uint32 rpcId]
[uint16 jsonLength]          // байты UTF-8 (или CP1251 от сервера — клиент сам конвертирует)
[char   jsonBytes[jsonLength]]
```

| Направление | `rpcId` | Макс. размер JSON | Назначение |
|---|---:|---:|---|
| Client → Server | `240` | `1024 B` | Клик по плитке «Семья» в планшете (`{"action":"tablet_app","app":"family"}`) |
| Server → Client | `241` | `4096 B` | Обновление профиля в планшете (`level`, `xp`, `xpMax`, `family`) |
| **Server → Client** | **`243`** | **`32768 B`** | Открыть / создать / обновить / закрыть UI семьи, показать toast или ошибку |
| **Client → Server** | **`244`** | **`4096 B`** | Любое действие игрока внутри экрана семьи |

> Для `rpcId = 243` клиент читает до **32 768 байт** (`uint16_t jsonLen <= 32768`). Остальные существующие обработчики (`215/216/217/220/221/241/242`) сохраняют прежний лимит `4096` байт.

---

## 2. Поток открытия системы семей

1. Игрок открывает планшет и нажимает **«Семья»** → клиент отправляет **`rpcId = 240`**:
   ```json
   {"action":"tablet_app","app":"family"}
   ```
   *(либо игрок вводит серверную команду вроде `/family` / `/fam`)*
2. Сервер проверяет, состоит ли игрок в семье:
   - **Не состоит** → отправляет **`rpcId = 243`** с `"mode":"create"`.
   - **Состоит** → отправляет **`rpcId = 243`** с `"mode":"show"` и полным состоянием семьи.
3. Все дальнейшие клики игрока (вкладки, приглашения, сейф, ранги, склад, капты и т.д.) приходят на сервер через **`rpcId = 244`**.
4. Сервер проверяет права/деньги/лимиты и отвечает **`rpcId = 243`** с `"mode":"update"` (только изменённые секции + опционально `"toast"`), либо `"mode":"toast"` / `"mode":"error"`, либо `"mode":"hide"`.

---

## 3. Server → Client (`rpcId = 243`)

### Режимы (`mode`)

| `mode` | Поведение клиента |
|---|---|
| `"create"` | Открывает экран создания семьи с предпросмотром `{RRGGBB}` и стоимостью `createCost`. |
| `"show"` | Скрывает загрузку/планшет/карту (если не открыт экран авторизации), применяет переданные поля и показывает главный экран семьи. Если указан `"section":"war"`, сразу открывает модалку войны за бизнес. |
| `"update"` | Обновляет **только переданные** поля (частичный патч поддерживается) и перерисовывает активную вкладку. |
| `"toast"` | Показывает всплывающее уведомление сверху (зелёная рамка; если `"type":3` — красная). Поле: `"message"` (или `"error"`). |
| `"error"` | Показывает красное уведомление. Поле: `"error"` (или `"message"`). |
| `"hide"` | Закрывает окно семьи, возвращает HUD/чат и разблокирует управление. |

### Все поддерживаемые поля в JSON (`mode`: `"show"` / `"update"` / `"create"`)

| Поле | Тип | Описание |
|---|---|---|
| `name` (алиас `family`) | `string` | Название семьи, поддерживает `{RRGGBB}`. |
| `myNick` | `string` | Ник текущего игрока (в правом верхнем углу). |
| `myRank` | `int` (`1..6`) | Текущий ранг игрока; в шапке выводится `ranks[myRank-1].name`. |
| `level` | `int` | Уровень семьи (`>= 1`). |
| `xp` | `int` | Текущий опыт семьи. |
| `xpMax` | `int` | Опыт до следующего уровня. |
| `slotsMax` | `int` | Макс. слотов участников (используется в `Онлайн X / slotsMax`, `Всего Y / slotsMax`). |
| `onlineCount` | `int` | Число участников онлайн (если не передано, клиент сам считает по `members[].online`). |
| `membersTotal` | `int` | Общее число участников (если не передано, берётся `members.length`). |
| `safeBalance` | `long` | Баланс сейфа (₽). |
| `safeLimit` | `long` | Максимальный лимит сейфа (₽). |
| `withdrawLimit` | `long` | Дневной лимит снятия для текущего ранга (₽). |
| `withdrawUsed` | `long` | Сколько игрок уже снял сегодня (₽). |
| `terrOwned` | `int` | Количество территорий семьи. |
| `terrTotal` | `int` | Общее количество территорий (по умолчанию `12`). |
| `createCost` | `long` | Цена создания семьи (для `mode: "create"`, по умолчанию `2000000`). |
| `stockOpen` | `bool` | Открыт ли склад для взятия предметов. |
| `stockLimitText` | `string` | Короткий текст лимита склада (напр. `"до 100 ед/день"`). |
| `warRules` | `string` | Строка правил в модалке «Война семей за бизнес». |
| `toast` | `string` | Опциональное уведомление при `show`/`update`/`create`. |
| `toastErr` | `bool` | `true` — красная рамка у `toast`. |
| `section` | `string` | Если `"war"` — автоматически открывает модалку войны за бизнес. |
| `house` | `object` | `{ "title": "Дом №14 · Рублёвка", "meta": "Парковка на 6 мест · Оплачен на 18 дн." }` |
| `ranks` | `array[6]` | Список рангов `1..6` (см. схему ниже). |
| `board` | `array` | Доска объявлений (вкладка «Информация»). |
| `members` | `array` | Состав семьи (вкладка «Состав»). |
| `safeLogs` | `array` | Лог операций сейфа (вкладка «В сейф Семьи»). |
| `upgrades` | `array` | Дорожная карта уровней (вкладка «Управление → Улучшения»). |
| `vehicles` | `array` | Автопарк (вкладка «Управление → Автопарк и дом»). |
| `quests` | `object` | `{ "daily": [...], "weekly": [...], "contracts": [...] }`. |
| `stock` | `array` | Слоты ресурсов на складе. |
| `stockLogs` | `array` | Лог операций склада. |
| `territories` | `array` | Список территорий (модалка «Война за бизнес»). |

### Схемы вложенных объектов

#### `ranks[]`
```json
{
  "id": 1,
  "name": "Ранг 1",
  "salary": 1000,
  "perms": {
    "invite": false,
    "kick": false,
    "stock": false,
    "safe": false,
    "capt": false,
    "board": false,
    "cars": true
  }
}
```
> При создании новой семьи передавайте стоковые `"Ранг 1"` .. `"Ранг 6"`. Клиент тоже использует их как fallback, если `name` пустой.

#### `board[]`
```json
{"author": "{1ED760}Ivan_Petrov", "time": "22:15", "text": "Сбор у дома в 20:00"}
```

#### `members[]`
```json
{"id": 104, "nick": "Ivan_Petrov", "rank": 6, "online": true, "lastSeen": "Онлайн", "warns": 0}
```

#### `safeLogs[]`
```json
{"who": "Ivan_Petrov", "time": "22:10", "reason": "Пополнение", "amount": 50000}
```
*(отрицательный `amount` отображается красным с `-`)*

#### `upgrades[]`
```json
{"lvl": 2, "desc": "25 слотов · +5% к доходу", "price": 1500000}
```

#### `vehicles[]`
```json
{"id": 1, "name": "BMW M5 F90", "status": "На парковке", "minRank": 3}
```

#### `quests`
```json
{
  "daily": [
    {"id": "d1", "title": "Отыграть 60 минут", "prog": 35, "max": 60, "cash": 25000, "xp": 30, "claimed": false}
  ],
  "weekly": [
    {"id": "w1", "title": "Выиграть 3 капта", "prog": 1, "max": 3, "cash": 150000, "xp": 200, "claimed": false}
  ],
  "contracts": [
    {"id": "c1", "name": "Доставка груза", "desc": "70% игроку · 30% в сейф + 40 XP"}
  ]
}
```

#### `stock[]` и `stockLogs[]`
```json
"stock": [
  {"key": "meds", "name": "Аптечки", "val": 120, "max": 500}
],
"stockLogs": [
  {"who": "Ivan_Petrov", "item": "Аптечки", "action": "put", "qty": 20, "time": "21:40"}
]
```
*(`action`: `"put"` — зелёный `+`, любое другое например `"take"` — красный `-`)*

#### `territories[]`
```json
{
  "id": 1,
  "name": "Промзона №1",
  "catLabel": "Обычная",
  "owner": "{1ED760}My Family",
  "income": "50 000 ₽/ч",
  "status": "free",
  "shield": "",
  "isOwn": false
}
```
*(`status`: `"free"` — можно забить капт, `"shield"` — отображает `Щит <shield>`, `"battle"` — `Идёт бой`; если `isOwn: true` — кнопка `Наша`)*

---

## 4. Client → Server (`rpcId = 244`)

Клиент **не меняет** состояние на сервере сам — каждое действие отправляется JSON-пакетом с `rpcId = 244`. Сервер обязан перепроверить ранг, права, баланс и валидировать строки (`{RRGGBB}`, длина, запрет инъекций/CRLF).

| `action` | Поля JSON | Когда отправляется |
|---|---|---|
| `create_family` | `name` (`string`, 3..24 видимых символа, допускает `{RRGGBB}`) | Кнопка «Создать семью» на экране создания |
| `tab` | `tab`: `"info"` \| `"members"` \| `"safe"` \| `"manage"` \| `"quests"` \| `"stock"` \| `"war"` | Переключение вкладки или открытие «Война за бизнес» (удобно для ленивой догрузки данных через `mode: "update"`) |
| `board_post` | `text` (`string`, до 180 символов, допускает `{RRGGBB}`) | Публикация объявления на доске |
| `invite` | `target` (`string` — ID или `Nick_Name`) | Кнопка «Пригласить в Семью» |
| `leave_family` | *(нет доп. полей)* | Подтверждение выхода из семьи |
| `member_action` | `memberId` (`int`), `nick` (`string`), `sub`: `"promote"` \| `"demote"` \| `"warn"` \| `"bonus"` \| `"kick"` | Действие в модалке участника |
| `safe_deposit` | `amount` (`int > 0`) | Пополнение сейфа (`+10k/+50k/+100k` или своя сумма) |
| `safe_withdraw` | `amount` (`int > 0`) | Снятие из сейфа |
| `rank_update` | `rank` (`1..6`), `name` (`string`, до 36 симв., с `{RRGGBB}`), `perms`: `{invite, kick, stock, safe, capt, board, cars}` | Кнопка «Сохранить» у ранга в `Управление → Ранги и права` |
| `salary_update` | `rank` (`1..6`), `salary` (`int`, `0..20000`, шаг `500`) | Отпускание ползунка в `Управление → Зарплаты` |
| `upgrade` | *(нет доп. полей)* | Кнопка «Улучшить» для следующего уровня |
| `veh_respawn` | `vehId` (`int`) | Кнопка «Респавн» авто семьи |
| `quest_claim` | `id` (`string`) | Кнопка «Забрать» выполненного задания |
| `contract_gps` | `id` (`string`) | Кнопка «GPS» у контракта |
| `stock_toggle` | `open` (`bool`) | Переключатель «Открыт / Закрыт» склада |
| `stock_op` | `op`: `"take"` \| `"put"`, `key` (`string`), `amount` (`int > 0`) | Подтверждение операции со складом |
| `capture_start` | `territoryId` (`int`) | Кнопка «Забить капт» в модалке войны |

---

## 5. Пример кода на Pawn (SA-MP / CRMP / open.mp)

```pawn
#define PACKET_CUSTOM_RPC     251
#define RPC_TABLET_ACTION     240
#define RPC_TABLET_PROFILE    241
#define RPC_FAMILY_UI         243
#define RPC_FAMILY_ACTION     244

stock SendFamilyUI(playerid, const json_utf8[])
{
    new len = strlen(json_utf8);
    if (len <= 0 || len > 32768) return 0;

    new BitStream:bs = BS_New();
    BS_WriteValue(bs,
        PR_UINT8,  PACKET_CUSTOM_RPC,
        PR_UINT32, RPC_FAMILY_UI,
        PR_UINT16, len
    );
    BS_WriteValue(bs, PR_STRING, json_utf8);
    // Примечание: убедитесь, что ваша обёртка Pawn.RakNet не дописывает лишний NUL
    // (клиент срезает завершающие \0, но лучше писать ровно len байт).
    PR_SendPacket(bs, playerid, PR_HIGH_PRIORITY, PR_RELIABLE_ORDERED);
    BS_Delete(bs);
    return 1;
}

stock OpenFamilyCreateScreen(playerid, createCost = 2000000)
{
    new buf[128];
    format(buf, sizeof buf, "{\"mode\":\"create\",\"createCost\":%d}", createCost);
    SendFamilyUI(playerid, buf);
}

stock SendFamilyToast(playerid, const msg[], bool:isError = false)
{
    new buf[256];
    format(buf, sizeof buf,
        "{\"mode\":\"%s\",\"message\":\"%s\"}",
        isError ? "error" : "toast", msg
    );
    SendFamilyUI(playerid, buf);
}

stock OnCustomPacket251(playerid, BitStream:bs)
{
    new rpcId, len;
    BS_IgnoreBits(bs, 8); // packet id 251
    BS_ReadValue(bs, PR_UINT32, rpcId, PR_UINT16, len);
    if (len <= 0 || len > 4096) return 1;

    new json[4097];
    BS_ReadValue(bs, PR_STRING, json, len);
    json[len] = '\0';

    if (rpcId == RPC_TABLET_ACTION)
    {
        // Проверяем {"action":"tablet_app","app":"family"}
        if (strfind(json, "\"family\"") != -1)
        {
            if (PlayerFamily[playerid] == 0)
                OpenFamilyCreateScreen(playerid, 2000000);
            else
                SendFamilyFullState(playerid, "show"); // сформировать JSON семьи
        }
    }
    else if (rpcId == RPC_FAMILY_ACTION)
    {
        // Разбор action: create_family, tab, board_post, invite, leave_family,
        // member_action, safe_deposit, safe_withdraw, rank_update, salary_update,
        // upgrade, veh_respawn, quest_claim, contract_gps, stock_toggle, stock_op, capture_start
        HandleFamilyClientAction(playerid, json);
    }
    return 1;
}
```

### Валидация `{RRGGBB}` на сервере
- Разрешайте только hex-теги вида `{[0-9A-Fa-f]{6}}` — запретите `\n`, `\r`, `"` и `\` (или экранируйте при сборке JSON).
- Длину названия семьи проверяйте по **видимым** символам (после удаления `{RRGGBB}`): `3..24` символа.
- По умолчанию при создании семьи создавайте 6 рангов с именами `"Ранг 1"`, `"Ранг 2"`, `"Ранг 3"`, `"Ранг 4"`, `"Ранг 5"`, `"Ранг 6"`.
- При смене названия семьи или входе игрока обновляйте также планшет через `rpcId = 241`:
  ```json
  {"level": 7, "xp": 17, "xpMax": 32, "family": "{1ED760}Green Squad"}
  ```
  *(пустая строка `""` сбрасывает отображение семьи в планшете).*

---

## 6. Файлы реализации в `samp210`

- UI и парсер `{RRGGBB}`: [FamilyOverlayManager.java](app/src/main/java/com/samp/mobile/game/ui/hud/FamilyOverlayManager.java)
- Ресурсы (8 XML): `app/src/main/res/drawable/gc_fam_*.xml`
- Интеграция с Activity / Back / HUD / Планшет:
  - [SAMP.java](app/src/main/java/com/samp/mobile/game/SAMP.java)
  - [TabletManager.java](app/src/main/java/com/samp/mobile/game/ui/hud/TabletManager.java)
- Сетевой приём `rpcId = 243` (до `32768 B`): [netgame.cpp](app/src/main/cpp/samp/net/netgame.cpp)
- JNI мост: [jniutil.h](app/src/main/cpp/samp/java/jniutil.h), [jniutil.cpp](app/src/main/cpp/samp/java/jniutil.cpp)
- Очередь отправки `rpcId = 244` и безопасная блокировка управления на игровом потоке: [main.cpp](app/src/main/cpp/samp/main.cpp)
