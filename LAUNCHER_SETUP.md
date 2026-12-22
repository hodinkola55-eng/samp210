# Настройка лаунчера GREEN CITY RP

Лаунчер загружает конфигурации напрямую из этого публичного репозитория (`raw.githubusercontent.com/hodinkola55-eng/samp210/main/`):

- `servers.json` — список серверов
- `stories.json` — карточки новостей на главном экране
- `version.json` — версия клиента, ссылка на APK, ссылка на кэш и ссылки на соцсети

---

## 1. Как настроить автоустановку кэша

1. Соберите папку с игровым кэшем (внутри должны быть `texdb/`, `data/`, `SAMP/`, `anim/`, `models/`, `Text/`, `Textures/` и т. д. — как в `Android/data/com.samp.mobile/files/`).
   - Файл `SAMP/settings.ini` и логи автоматически **не перезаписываются**, если уже существуют у игрока.
   - Даже если внутри ZIP есть лишняя обёртка `files/...` или `com.samp.mobile/files/...`, лаунчер снимет её автоматически.
2. Запакуйте кэш в `.zip` (например `cache.zip`, до 2 ГБ для GitHub Releases).
3. Загрузите `cache.zip`:
   - **Проще всего**: создать Release на GitHub (вкладка *Releases* → *Draft a new release*, прикрепить `cache.zip`). Прямая ссылка будет вида:
     `https://github.com/hodinkola55-eng/samp210/releases/download/cache-v1/cache.zip`
   - Либо на любой прямой HTTPS-хостинг (S3, Cloudflare R2, VPS, nginx).
     *(Google Drive / Яндекс.Диск не дают прямую ссылку без HTML-страницы — нужен именно direct download URL.)*
4. Откройте `version.json` на GitHub и заполните:
   ```json
   "cache_version": 1,
   "cache_size_mb": 1200,
   "cache_zip_url": "https://github.com/hodinkola55-eng/samp210/releases/download/cache-v1/cache.zip"
   ```
5. Когда вы захотите обновить кэш у всех игроков — загрузите новый архив и увеличьте `cache_version` (например с `1` на `2`).

*(Поддерживается также старый формат пофайлового манифеста через поля `cache_files_url` и `cache_base_url`.)*

---

## 2. Как выпустить обновление лаунчера (чтобы друзей просило обновиться)

1. В файле `app/build.gradle` увеличьте:
   - `versionCode` (например с `105` на `106`) — **обязательно**, именно по нему лаунчер определяет обновление!
   - `versionName` (например с `"0.8.2.1"` на `"0.8.3.0"`).
2. Запушьте изменения в `main` — GitHub Actions соберёт новый `app-debug.apk`.
   *(Ключ подписи `app/crmp.keystore` не меняйте, иначе Android не даст обновить поверх старой версии!)*
3. Создайте новый GitHub Release (например тег `v0.8.3.0`) и прикрепите собранный `app-debug.apk` (именно с именем `app-debug.apk`, чтобы работала ссылка `releases/latest/download/app-debug.apk`, либо укажите свою ссылку в `apk_url`).
4. Отредактируйте `version.json`:
   ```json
   "version_code": 106,
   "version_name": "0.8.3.0",
   "apk_url": "https://github.com/hodinkola55-eng/samp210/releases/latest/download/app-debug.apk",
   "changelog": "Что нового:\n• ...",
   "force_update": false
   ```
   - `force_update: false` — игрок может нажать «Обновить» или «Позже».
   - `force_update: true` — без обновления зайти нельзя.
5. Через 1–5 минут (кэш GitHub raw) у всех друзей при открытии лаунчера появится окно обновления, он сам скачает APK и запустит установщик.

---

## 3. Как редактировать серверы, новости и соцсети

- **`servers.json`** — добавьте или измените сервер (`name`, `ip`, `port`, `maxplayers`, `mode`, `language`, `badge`, `primary`). Онлайн подтягивается ещё и напрямую по UDP-запросу с сервера.
- **`stories.json`** — добавьте карточки новостей (`badge`, `title`, `subtitle`, `image` — прямая HTTPS-ссылка на картинку, `action_url` и `action_label` — необязательная кнопка).
- **`version.json → links`** — укажите ссылки на `telegram`, `discord`, `website`. Пустые ссылки автоматически скрываются на главном экране.
