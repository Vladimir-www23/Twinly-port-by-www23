<p align="center">
  <img src="src/main/resources/assets/twinly/icon_menu.png" width="84" height="84" alt="Twinly">
</p>

<h1 align="center">Twinly</h1>

<p align="center"><b>Два аккаунта на одном сервере в одном клиенте Minecraft</b><br>
<a href="https://github.com/Vladimir-www23/Twinly-port-by-www23/releases/download/v1.4.8/Twinly-1.4.8-26.3-fabric.jar">Скачать Twinly 1.4.8 для 26.3 (.jar)</a> · <a href="#start">Установка</a> · Minecraft Java 26.1–26.3 / Fabric</p>

Подключите основной аккаунт и твинка к одному серверу в одном клиенте Minecraft. Играйте за любого из них, а второй останется онлайн: можно, например, передать ему вещи и тут же переключиться обратно. Запускать вторую копию игры или заново заходить на сервер не нужно.

![Два аккаунта на одном сервере: основной на экране, твинк остаётся в фоне](docs/overview/sessions.jpg)

## Аккаунты и голос

Откройте «Сессии» и переключайтесь по клику или через <kbd>Alt</kbd> + <kbd>1</kbd>…<kbd>9</kbd>. Чтобы вернуться в главное меню и остаться онлайн, наведите курсор на активную сессию и нажмите на домик. Для возврата откройте Twinly и выберите эту сессию. Для игры двумя аккаунтами в **одном** одиночном мире откройте его для LAN.

Можно оставить персонажа на сервере и открыть одиночный мир на том же аккаунте. Например, проверить постройку в креативе и вернуться на сервер без переподключения. Когда закрытый одиночный мир уходит в фон, Twinly ставит на паузу мир и местного игрока. Если мир открыт по LAN, игра в нём продолжается.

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

С **Mouse Tweaks** работает перенос колёсиком, с **Inventory Essentials** можно переносить предметы по одному. **Simple Shulker Preview** добавляет значок содержимого и полоску заполнения. В обычном чате можно выбрать подключённый аккаунт и ответить от него, не меняя игровой мир. Подсказки по Tab берутся из выбранного чата. Кнопка `@` со счётчиком внизу справа переводит к очередному непрочитанному упоминанию. История чата хранится отдельно по аккаунтам и подключениям; в настройках можно выбрать общую или раздельную историю команд. С **Chat Patches 8.0.0** на 26.3 проверены поиск по выбранной сессии, метки времени, сворачивание повторов и восстановление истории. Старый общий архив не переписывается.

**JourneyMap.** Twinly 1.4.6 не смешивает записи разных миров при переключении сессий, если JourneyMap использует для них отдельные папки. Общая папка остаётся общей. Правка включается для JourneyMap 6.0.0-beta.66/.67 на 26.1 и 6.0.10/6.0.12 на 26.2 и 26.3. Старые смешанные карты автоматически не восстановятся. Перед проверкой сделайте резервную копию карт и путевых меток. После переключения карта может открыться с небольшой задержкой. Это исправление записей карт, а не гарантия, что рывки при переходах исчезнут.

**Xaero.** В проверенных версиях World Map могла не начать запись второго мира после фонового подключения. При прямом входе в тот же мир карта записывалась. Тестовая правка восстановила запись, но утяжелила часть переходов и в этот выпуск не входит. Разделение путевых меток не подтверждено.

**Chat History Tracker 1.3.3 (26.3).** Отдельные чаты Twinly работают, но Tracker сохраняет чаты обоих аккаунтов и может сохранять введённые команды в своём общем файле. Не прикладывайте этот файл вместо отчёта Twinly без проверки его содержимого.

**Экспериментальные исправления.** В настройках Twinly можно по отдельности включить опции для популярных клиентских модов и режим перехода до возврата управления. Все выключены по умолчанию. [Список и ограничения экспериментов](docs/EXPERIMENTS-1.4.8.md). JourneyMap может отложить открытие новой карты до освобождения очереди чанков (до 750 мс, без отмены обязательного ожидания записи); Chat Patches восстанавливает сохранённую переписку меньшими порциями после переключения. Они не гарантируют повышение FPS. Проверьте по одному на копии основной сборки. Причина ранее наблюдавшегося редкого вылета звукового движка не подтверждена.

## Оформление и настройки

Выберите тему или задайте свои цвета. Логотип и подпись адреса подстраиваются под неё. При смене аккаунта для короткого уведомления можно отдельно выбрать вид, положение и масштаб. Боковая панель сжимается под видимые поля; при выравнивании по ширине можно выбрать, от какого края начинается текст. В **Mod Menu** есть прямой вход в настройки Twinly.

| Масштаб меню и панели | Уведомление с предпросмотром |
| :---: | :---: |
| ![Настройки оформления Twinly](docs/overview/settings.png) | ![Редактор уведомлений: положение, масштаб и время показа](docs/overview/notifications.jpg) |

| Готовые темы | Своя палитра |
| :---: | :---: |
| ![Список стандартных тем](docs/overview/themes.png) | ![Палитра с HEX-кодом](docs/overview/theme-editor.png) |

![Настройки переключения и выбора показателей](docs/overview/keys.jpg)

<a id="start"></a>
## Установка

Файлы: [для 26.3](https://github.com/Vladimir-www23/Twinly-port-by-www23/releases/download/v1.4.8/Twinly-1.4.8-26.3-fabric.jar), [для 26.2](https://github.com/Vladimir-www23/Twinly-port-by-www23/releases/download/v1.4.8/Twinly-1.4.8-26.2-fabric.jar), [для 26.1](https://github.com/Vladimir-www23/Twinly-port-by-www23/releases/download/v1.4.8/Twinly-1.4.8-26.1-fabric.jar). Не устанавливайте больше одного JAR Twinly.

1. Нужны Minecraft Java **26.3, 26.2 или 26.1** (под свою версию скачайте отдельный JAR), **Java 25**, [Fabric Loader](https://fabricmc.net/use/) **0.19.5+** и [Fabric API](https://modrinth.com/mod/fabric-api) для этой версии.
2. Положите выбранный JAR в `mods`, уберите старый активный JAR Twinly и перезапустите игру.
3. Откройте Twinly клавишей <kbd>&#96;</kbd> (обычно <kbd>Ё</kbd>, можно переназначить) или значком Twinly в списке серверов либо в меню паузы. Выберите профиль в «Аккаунтах» и зайдите в мир или на сервер через «Сессии».

Twinly ставится только на клиент. Учитывайте правила сервера о дополнительных аккаунтах.

<details>
<summary>Сборка из исходников и ошибки / Build and issues</summary>

Нужен JDK 25: `./gradlew build` (Linux/macOS) или `.\gradlew.bat build` (Windows). Локальная сборка: `build/libs/twinly-1.4.8.jar`. Имя файла в GitHub Releases отличается. О проблемах можно написать в [Issues](https://github.com/Vladimir-www23/Twinly-port-by-www23/issues). Не публикуйте папку `twinly` и данные входа.

Для 26.2 или 26.1 из общего дерева выполните `python tools/prepare_port.py 26.2` или `python tools/prepare_port.py 26.1`, затем запустите Gradle `build` в созданной папке `build/ports/<версия>`. Скрипт не меняет общий исходник 26.3.

</details>

<a id="english"></a>

<details>
<summary>English</summary>

Play two accounts on the same server in one Minecraft client and switch between them without reconnecting. You can also keep the same account on a server while playing in a private single-player world. A private single-player world pauses while parked; a world shared over LAN keeps running. Access chat, inventory, crafting, and shulker previews from the hub. Tab suggestions follow the selected chat without switching the active world. Twinly keeps Simple Voice Chat connected but mutes the background session. Requires Minecraft Java 26.1, 26.2 or 26.3 (pick the matching JAR), Java 25, Fabric Loader 0.19.5+, and Fabric API. Put the JAR in `mods` and open Twinly with the grave accent key (rebindable) or the Twinly icon in the server list or pause menu.

**JourneyMap:** When JourneyMap uses separate directories, Twinly 1.4.6 keeps map writes in their intended worlds during session switches. A shared directory stays shared. The guard is enabled with JourneyMap 6.0.0-beta.66/.67 on 26.1 or 6.0.10/6.0.12 on 26.2 and 26.3. It does not repair previously mixed maps. Back up maps and waypoints before testing; the map can take a moment to open after a switch. This change does not guarantee stutter-free transitions.

**Xaero:** In the tested versions, World Map may not save the second world after a background join. Joining that world directly worked in the 26.3 control. The experimental fix is not included. Waypoint isolation has not been confirmed.

**Flashback:** Record with just one connected session. Finish recording before switching, parking or adding sessions. Pausing is not enough. Twinly does not control or isolate recordings.

</details>

## Лицензия

Исходный код распространяется по [лицензии MIT](LICENSE).

Шрифты: [Inter](https://github.com/rsms/inter) ([SIL OFL 1.1](docs/Inter-OFL.txt)), [Codicons](https://github.com/microsoft/vscode-codicons) ([CC BY 4.0](https://creativecommons.org/licenses/by/4.0/)). [Сведения об авторах и лицензиях шрифтов](src/main/resources/assets/twinly/font/licenses.txt).

Неофициальный проект. Не одобрен Mojang или Microsoft и не связан с ними.

## Как записать подвисание

1. Откройте **«Диагностика»**, включите **«Запись диагностики»** и играйте как обычно. Twinly сам отметит рывки и скачки задержки. Подождите хотя бы 2 секунды после рывка, до 30 секунд после смены мира или минуту после закрытия фоновой сессии.
2. Выключите запись и нажмите **«Экспорт CSV…»**. В предпросмотре проверьте, что попадёт в файл, и нажмите **«Сохранить на ПК»**. В папке `logs/twinly` появится один CSV. В имени файла указаны версия Twinly, дата и время начала последнего записанного эпизода.
3. Чтобы сообщить об ошибке, откройте **«Сообщить о проблеме»** → [GitHub Issues](https://github.com/Vladimir-www23/Twinly-port-by-www23/issues). Укажите версии Minecraft, Fabric и Twinly и что вы делали перед рывком. При необходимости приложите CSV вручную. Обычный `latest.log` может содержать личные данные.

**Характеристики ПК** по умолчанию выключены. Нажмите **«Подробнее»**, чтобы увидеть список полей. Если включить эту опцию, значения появятся в начале того же CSV. Их можно исключить перед сохранением. Twinly ничего не отправляет автоматически.

В начале CSV v2.2 есть краткая хронология. В каждой строке указано местное время со смещением UTC и время относительно события. Для кадров от 100 мс Twinly отдельно отмечает доступные этапы подготовки, отрисовки мира и вывода кадра. Это время на стороне клиента, не замер нагрузки на GPU. Задержка ответа сервера включает время обработки и не показывает потери пакетов. Совпадение с рывком не доказывает его причину.

**Проверьте файл до прикрепления.** [GitHub загружает вложения сразу](https://docs.github.com/en/get-started/writing-on-github/working-with-advanced-formatting/attaching-files), ещё до публикации обращения. Вложения в этом публичном репозитории доступны без входа.
