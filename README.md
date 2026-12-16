<p align="center">
  <img src="src/main/resources/assets/twinly/icon_menu.png" width="84" height="84" alt="Twinly">
</p>

<h1 align="center">twinly by www23</h1>

<p align="center"><b>Два аккаунта на одном сервере в одном клиенте Minecraft</b><br>
<a href="https://github.com/Vladimir-www23/Twinly-port-by-www23/releases/download/v1.4.5/Twinly-1.4.5-26.3-fabric.jar">Скачать Twinly 1.4.5 (предрелиз) для 26.3 (.jar)</a> · <a href="#start">Установка</a> · Minecraft Java 26.1–26.3 / Fabric</p>

Подключите основной аккаунт и твинка к одному серверу в одном клиенте Minecraft. Играйте за любого из них, а второй останется онлайн: можно, например, передать ему вещи и тут же переключиться обратно. Запускать вторую копию игры или заново заходить на сервер не нужно.

![Два аккаунта на одном сервере: основной на экране, твинк остаётся в фоне](docs/overview/sessions.jpg)

## Аккаунты и голос

Откройте «Сессии» и переключайтесь по клику или через <kbd>Alt</kbd> + <kbd>1</kbd>…<kbd>9</kbd>. Чтобы вернуться в главное меню и остаться онлайн, наведите курсор на активную сессию и нажмите на домик. Для возврата откройте Twinly и выберите эту сессию. Для игры двумя аккаунтами в **одном** одиночном мире откройте его для LAN.

Можно оставить персонажа на сервере и открыть одиночный мир на том же аккаунте. Например, проверить постройку в креативе и вернуться на сервер без переподключения.

| Сервер и одиночный мир на одном аккаунте | Профили лаунчера, Microsoft и офлайн |
| :---: | :---: |
| ![Один аккаунт в двух сессиях: сервер на экране, одиночный мир в фоне](docs/overview/server-and-solo.jpg) | ![Управление аккаунтами](docs/overview/accounts.jpg) |

На первом кадре твинк остаётся онлайн и виден на панели, хотя вы играете за основной аккаунт. **Simple Voice Chat** держит соединение, но выключает микрофон и звук фонового персонажа. При возврате восстанавливаются прежние настройки.

На втором кадре панель показана крупнее. Её можно перенести, изменить масштаб и выравнивание, например растянуть по ширине. Вы сами выбираете, какие данные видеть, например пинг и загрузку ЦП.

| Твинк онлайн, голос в фоне выключен | Панель аккаунтов крупным планом |
| :---: | :---: |
| ![Панель двух аккаунтов и значок выключенного голоса у фонового персонажа](docs/overview/voice.jpg) | [![Панель с пингом и ЦП двух аккаунтов](docs/overview/hud-detail.jpg)](docs/overview/hud.jpg) |

**Flashback.** Для записи оставьте подключённым только один аккаунт. Пока запись идёт или поставлена на паузу, Twinly не переключает активную сессию, не оставляет её в фоне и не подключает новые аккаунты. Завершите запись в Flashback и повторите действие. Twinly не управляет записью и не разделяет её по аккаунтам.

## Чат, инвентарь и шалкеры

Из «Сессий» можно принять телепортацию, написать в чат другого персонажа, переложить вещи или скрафтить предмет в сетке 2×2. ПКМ по шалкеру показывает содержимое даже без отдельного мода. Просмотр не меняет предметы внутри.

| Чат с подсказкой «Принять» | Инвентарь и крафт 2×2 |
| :---: | :---: |
| ![Чат фонового аккаунта](docs/overview/chat.jpg) | ![Инвентарь и экипировка в Twinly](docs/overview/inventory.jpg) |

![Все слоты шалкера видны в окне предпросмотра](docs/overview/shulker.jpg)

С **Mouse Tweaks** работает перенос колёсиком, с **Inventory Essentials** можно переносить предметы по одному. **Simple Shulker Preview** добавляет значок содержимого и полоску заполнения. В обычном чате можно выбрать подключённый аккаунт и ответить от него, не меняя игровой мир. Кнопка `@` помогает найти непрочитанные упоминания. История чата хранится отдельно по аккаунтам и подключениям; в настройках можно выбрать общую или раздельную историю команд. С **Chat Patches 8.0.0** на 26.3 проверены поиск по выбранной сессии, метки времени, сворачивание повторов и восстановление истории. Старый общий архив не переписывается.

**JourneyMap.** В тестах с несколькими сессиями данные попадали в чужую карту: на 26.3 с JourneyMap 6.0.10 и 6.0.12, а также на 26.2 с 6.0.12. На 26.3 смена измерения фоновой сессией могла вызвать рывок без переключения аккаунтов. Обновление JourneyMap не устранило проблему. Если карты важны, не используйте JourneyMap с несколькими сессиями на разных серверах в одном клиенте.

**Xaero.** В проверенных версиях World Map могла не начать запись второго мира после фонового подключения. При прямом входе в тот же мир карта записывалась. Тестовая правка восстановила запись, но утяжелила часть переходов и в этот выпуск не входит. Разделение путевых меток не подтверждено.

**Chat History Tracker 1.3.3 (26.3).** Отдельные чаты Twinly работают, но сам Tracker по-прежнему сохраняет чаты обоих аккаунтов в один свой файл.

**Тестовый выпуск.** В двух облачных прогонах на 26.3 клиент завершился с ошибкой звукового движка. В восьми последующих сравнительных прогонах 1.4.4 и 1.4.5 вылет не повторился; причина не подтверждена. Для основной сборки пока лучше оставить стабильную версию.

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

Файлы: [для 26.3](https://github.com/Vladimir-www23/Twinly-port-by-www23/releases/download/v1.4.5/Twinly-1.4.5-26.3-fabric.jar), [для 26.2](https://github.com/Vladimir-www23/Twinly-port-by-www23/releases/download/v1.4.5/Twinly-1.4.5-26.2-fabric.jar), [для 26.1](https://github.com/Vladimir-www23/Twinly-port-by-www23/releases/download/v1.4.5/Twinly-1.4.5-26.1-fabric.jar). Не устанавливайте больше одного JAR Twinly.

1. Нужны Minecraft Java **26.3, 26.2 или 26.1** (под свою версию скачайте отдельный JAR), **Java 25**, [Fabric Loader](https://fabricmc.net/use/) **0.19.5+** и [Fabric API](https://modrinth.com/mod/fabric-api) для этой версии.
2. Положите выбранный JAR в `mods`, уберите старый активный JAR Twinly и перезапустите игру.
3. Откройте Twinly клавишей <kbd>&#96;</kbd> (обычно <kbd>Ё</kbd>, можно переназначить) или значком Twinly в списке серверов либо в меню паузы. Выберите профиль в «Аккаунтах» и зайдите в мир или на сервер через «Сессии».

Twinly ставится только на клиент. Учитывайте правила сервера о дополнительных аккаунтах.

<details>
<summary>Сборка из исходников и ошибки / Build and issues</summary>

Нужен JDK 25: `./gradlew build` (Linux/macOS) или `.\gradlew.bat build` (Windows). Локальная сборка: `build/libs/twinly-1.4.5.jar`. Имя файла в GitHub Releases отличается. О проблемах можно написать в [Issues](https://github.com/Vladimir-www23/Twinly-port-by-www23/issues). Не публикуйте папку `twinly` и данные входа.

Для 26.2 или 26.1 из общего дерева выполните `python tools/prepare_port.py 26.2` или `python tools/prepare_port.py 26.1`, затем запустите Gradle `build` в созданной папке `build/ports/<версия>`. Скрипт не меняет общий исходник 26.3.

</details>

<a id="english"></a>

<details>
<summary>English</summary>

Play two accounts on the same server in one Minecraft client and switch between them without reconnecting. You can also keep the same account on a server while playing in a private single-player world. Access chat, inventory, crafting, and shulker previews from the hub. Twinly keeps Simple Voice Chat connected but mutes the background session. Requires Minecraft Java 26.1, 26.2 or 26.3 (pick the matching JAR), Java 25, Fabric Loader 0.19.5+, and Fabric API. Put the JAR in `mods` and open Twinly with the grave accent key (rebindable) or the Twinly icon in the server list or pause menu.

**JourneyMap:** Wrong-world map data was reproduced on 26.3 (JourneyMap 6.0.10 and 6.0.12) and 26.2 (6.0.12). On 26.3, a background dimension change can also stall the foreground client. Avoid this combination if you rely on your maps.

**Xaero:** In the tested versions, World Map may not save the second world after a background join. Joining that world directly worked in the 26.3 control. The experimental fix is not included. Waypoint isolation has not been confirmed.

**Flashback:** Record with just one connected session. Finish recording before switching, parking or adding sessions. Pausing is not enough. Twinly does not control or isolate recordings.

</details>

## Авторы и лицензия

Порт на Fabric 26.3 и доработки: **www23**. Основано на [Twinly от Spolzer](https://github.com/SpolzerMod/twinly). Исходный код распространяется по [лицензии MIT](LICENSE), © 2026 Spolzer.

Шрифты: [Inter](https://github.com/rsms/inter) ([SIL OFL 1.1](docs/Inter-OFL.txt)), [Codicons](https://github.com/microsoft/vscode-codicons) ([CC BY 4.0](https://creativecommons.org/licenses/by/4.0/)). [Сведения об авторах и лицензиях шрифтов](src/main/resources/assets/twinly/font/licenses.txt).

Неофициальный проект. Не одобрен Mojang или Microsoft и не связан с ними.

## Как записать подвисание

![Диагностика в предыдущей версии Twinly](docs/overview/diagnostics.jpg)

1. Откройте **«Диагностика» → «События»**, включите **«Запись диагностики»** и продолжайте играть. Мод сам сохраняет несколько заметных пауз с событиями до и после. Если рывок случился после закрытия фоновой сессии, дайте записи ещё минуту. Для ручной отметки есть **«Записать сейчас»**.
2. Нажмите **«Экспорт CSV…»**. Проверьте предпросмотр и сохраните отчёт в `logs/twinly`. В CSV v2.1 видны время кадров, долгие тики, этапы загрузки и задержка ответа сервера, когда её удалось измерить. Задержка включает ожидание обработки и не показывает потери пакетов. Совпадение с рывком само по себе не доказывает его причину.
3. Через **«Сообщить о проблеме»** откройте [GitHub Issues](https://github.com/Vladimir-www23/Twinly-port-by-www23/issues). Укажите версии Minecraft, Fabric и Twinly, что вы делали и как долго длилась пауза. При необходимости приложите проверенный CSV Twinly. Обычный `latest.log` не обезличен.

**Характеристики ПК** выключены по умолчанию. Их можно включить отдельно, просмотреть и сохранить в отдельный `.pc.txt` или оставить его за пределами отчёта. Для обычного сообщения о баге этот файл не нужен. Twinly сам ничего не отправляет.

**Проверьте файл до прикрепления.** [GitHub загружает вложения сразу](https://docs.github.com/en/get-started/writing-on-github/working-with-advanced-formatting/attaching-files), ещё до публикации обращения. Вложения в этом публичном репозитории доступны без входа.
