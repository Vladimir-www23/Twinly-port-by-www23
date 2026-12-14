<p align="center">
  <img src="src/main/resources/assets/twinly/icon_menu.png" width="84" height="84" alt="Twinly">
</p>

<h1 align="center">twinly by www23</h1>

<p align="center"><b>Сервер и одиночный мир в одном окне Minecraft</b><br>
<a href="https://github.com/Vladimir-www23/Twinly-port-by-www23/releases/download/v1.4.0/twinly-1.4.0.jar">Скачать Twinly 1.4.0 (.jar)</a> · <a href="#start">Установка</a> · Minecraft Java 26.3 / Fabric</p>

Оставьте персонажа на сервере и откройте одиночный мир **на том же аккаунте**. Можно проверить постройку в креативе и вернуться без переподключения. Вторая копия Minecraft не нужна.

![Один аккаунт в двух сессиях: сервер на экране, одиночный мир в фоне](docs/overview/server-and-solo.jpg)

## Аккаунты и голос

Откройте «Сессии» и переключайтесь по клику или через <kbd>Alt</kbd> + <kbd>1</kbd>…<kbd>9</kbd>. Домик возвращает в главное меню, оставляя серверную сессию онлайн. Для игры двумя аккаунтами в **одном** одиночном мире откройте его для LAN.

| Активный и фоновый аккаунты | Профили лаунчера, Microsoft и офлайн |
| :---: | :---: |
| ![Список активных сессий Twinly](docs/overview/sessions.jpg) | ![Управление аккаунтами](docs/overview/accounts.jpg) |

**Simple Voice Chat** остаётся подключённым: Twinly выключает микрофон и звук в фоне, а при возврате восстанавливает прежние настройки.

| Голос у фонового персонажа выключен | Панель аккаунтов поверх игры |
| :---: | :---: |
| ![Значок выключенного звука рядом с фоновым персонажем](docs/overview/voice.jpg) | ![Пинг и ЦП двух аккаунтов](docs/overview/hud.jpg) |

## Чат, инвентарь и шалкеры

Из «Сессий» можно принять телепортацию, написать в чат другого персонажа, переложить вещи или скрафтить предмет в сетке 2×2. ПКМ по шалкеру показывает содержимое даже без отдельного мода. Просмотр не меняет предметы внутри.

| Чат с подсказкой «Принять» | Инвентарь и крафт 2×2 |
| :---: | :---: |
| ![Чат фонового аккаунта](docs/overview/chat.jpg) | ![Инвентарь и экипировка в Twinly](docs/overview/inventory.jpg) |

![Все слоты шалкера видны в окне предпросмотра](docs/overview/shulker.jpg)

С **Mouse Tweaks** работает перенос колёсиком, с **Inventory Essentials** можно переносить предметы по одному. **Simple Shulker Preview** добавляет значок содержимого и полоску заполнения. Для **Chat Patches** сохраняются метки времени.

## Оформление и настройки

Выберите тему или задайте свои цвета. Положение, масштаб и длительность уведомлений можно настроить на живом примере. В **Mod Menu** есть прямой вход в настройки Twinly.

| Масштаб меню и панели | Уведомление с предпросмотром |
| :---: | :---: |
| ![Настройки оформления Twinly](docs/overview/settings.png) | ![Редактор уведомлений: положение, масштаб и время показа](docs/overview/notifications.jpg) |

| Готовые темы | Своя палитра |
| :---: | :---: |
| ![Список стандартных тем](docs/overview/themes.png) | ![Палитра с HEX-кодом](docs/overview/theme-editor.png) |

![Настройки переключения и выбора показателей](docs/overview/keys.jpg)

<a id="start"></a>
## Установка

1. Нужны Minecraft Java **26.3**, **Java 25**, [Fabric Loader](https://fabricmc.net/use/) **0.19.5+** и [Fabric API для 26.3](https://modrinth.com/mod/fabric-api).
2. Положите `twinly-1.4.0.jar` в папку `mods`, уберите старый активный JAR Twinly и перезапустите игру.
3. Нажмите <kbd>&#96;</kbd> (обычно <kbd>Ё</kbd>) или кнопку с двумя карточками в паузе либо списке серверов. Выберите профиль в «Аккаунтах» и зайдите в мир или на сервер через «Сессии».

Twinly ставится только на клиент. Учитывайте правила сервера о дополнительных аккаунтах.

<details>
<summary>Сборка из исходников и ошибки / Build and issues</summary>

Нужен JDK 25: `./gradlew build` (Linux/macOS) или `.\gradlew.bat build` (Windows). Файл: `build/libs/twinly-1.4.0.jar`. О проблемах можно написать в [Issues](https://github.com/Vladimir-www23/Twinly-port-by-www23/issues). Не публикуйте папку `twinly` и данные входа.

</details>

<a id="english"></a>

<details>
<summary>English</summary>

Use the same account on a server and in a private single-player world at the same time. Twinly lets you switch between sessions, mute background Simple Voice Chat, and access chat, inventory, crafting, and shulker previews from one client. Requires Minecraft Java 26.3, Java 25, Fabric Loader 0.19.5+, and Fabric API. Put the JAR in `mods` and open Twinly with the grave accent key.

</details>

## Авторы и лицензия

Порт на Fabric 26.3 и доработки: **www23**. Основано на [Twinly от Spolzer](https://github.com/SpolzerMod/twinly). Исходный код распространяется по [лицензии MIT](LICENSE), © 2026 Spolzer.

Шрифты: [Inter](https://github.com/rsms/inter) ([SIL OFL 1.1](docs/Inter-OFL.txt)), [Codicons](https://github.com/microsoft/vscode-codicons) ([CC BY 4.0](https://creativecommons.org/licenses/by/4.0/)). [Сведения об авторах и лицензиях шрифтов](src/main/resources/assets/twinly/font/licenses.txt).

Неофициальный проект. Не одобрен Mojang или Microsoft и не связан с ними.

## Рывки при переключении аккаунтов?

![Вкладка «Диагностика» в Twinly](docs/overview/diagnostics.jpg)

Если при переключении игра подвисает, откройте **«Диагностика» → «Запись переключений»**. Включите запись, подождите 2 секунды, переключитесь между аккаунтами и подождите ещё 2 секунды. Нажмите **«Экспорт CSV»** и приложите файл к [сообщению об ошибке на GitHub](https://github.com/Vladimir-www23/Twinly-port-by-www23/issues/new). Запись поможет разработчику разобраться, откуда берутся рывки и что можно исправить в следующих обновлениях.
