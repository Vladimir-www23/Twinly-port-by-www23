<p align="center">
  <img src="src/main/resources/assets/twinly/icon_menu.png" width="90" height="90" alt="Twinly">
</p>

<h1 align="center">twinly by www23</h1>

<p align="center"><strong>Несколько сессий Minecraft в одном окне</strong><br>
Twinly 1.4.0 · Minecraft Java 26.3 · Fabric · Только на клиенте</p>

Строите склад на сервере и хотите сначала проверить сортировку в креативе? Откройте одиночный мир **на том же аккаунте**. Персонаж останется на сервере. Когда схема заработает, вернитесь к нему без переподключения. Второй экземпляр Minecraft запускать не нужно.

![Две сессии в Twinly: активный аккаунт и аккаунт в фоне](docs/overview/sessions.jpg)

## Два аккаунта и голосовой чат

Переключайтесь между подключёнными аккаунтами по клику или через <kbd>Alt</kbd> + <kbd>1</kbd>…<kbd>9</kbd>. У каждого свой чат и инвентарь. Нажмите на домик в строке активной серверной сессии, чтобы вернуться в главное меню и остаться на сервере.

Twinly сохраняет соединение с **Simple Voice Chat**, но у фонового персонажа отключает микрофон и звук. Если оба персонажа стоят рядом, голос собеседника не дублируется. При переключении обратно вернутся прежние настройки. Если вы сами выключили микрофон, он не включится без вашего участия.

## Чат и инвентарь без переключения

Допустим, вы проверяете сортировку в одиночном мире, а на сервере пришёл запрос на телепортацию. Откройте чат серверного персонажа и нажмите «Принять». Там же можно посмотреть подсказки, написать сообщение или выполнить команду от его имени.

Чтобы проверить, хватит ли материалов на стройку, разверните строку персонажа. В его инвентаре можно переложить вещи, сменить экипировку или скрафтить предмет в сетке 2×2.

Нажмите ПКМ по шалкеру, чтобы увидеть все 27 слотов. Ставить ящик на землю или устанавливать мод на предпросмотр не нужно. Менять содержимое шалкера в этом окне нельзя.

| Инвентарь и крафт 2×2 | Содержимое шалкера |
| :---: | :---: |
| ![Инвентарь аккаунта в меню Twinly](docs/overview/inventory.jpg) | ![Предпросмотр содержимого шалкера](docs/overview/shulker.jpg) |

### Совместимость с привычными модами

Если у вас установлен **Mouse Tweaks**, в инвентаре Twinly можно переносить предметы колёсиком. С **Inventory Essentials** по умолчанию работает <kbd>Ctrl</kbd> + ЛКМ для переноса по одному предмету. **Simple Shulker Preview** добавляет на иконку шалкера значок содержимого и полоску заполнения. В чате сохраняются метки времени **Chat Patches**.

<a id="start"></a>
## Как начать

1. Для Minecraft Java **26.3** нужны **Java 25**, [Fabric Loader](https://fabricmc.net/use/) **0.19.5+** и [Fabric API для 26.3](https://modrinth.com/mod/fabric-api). Положите `twinly-1.4.0.jar` в папку `mods` и перезапустите игру. Оставьте только один активный JAR Twinly. [Сборка из исходников](#build).
2. Откройте Twinly клавишей <kbd>&#96;</kbd> (обычно <kbd>Ё</kbd>) или кнопкой с двумя карточками в меню паузы либо списке серверов. В «Аккаунтах» выберите профиль лаунчера или добавьте другой.
3. В «Сессиях» нажмите «Подключить» для входа на сервер или «Одиночная игра», чтобы открыть своё сохранение. Чтобы закрыть только одиночный мир, выберите «Сохранить и выйти из мира» у его владельца.

Чтобы держать сервер и одиночный мир открытыми одновременно, LAN не нужен. А чтобы зайти вторым аккаунтом **в тот же мир**, откройте его для локальной сети и нажмите «Подключить второй аккаунт». Учитывайте правила своего сервера о дополнительных аккаунтах и бездействии.

## Настройка интерфейса

В настройках можно сменить тему, переназначить клавиши и выбрать, что показывать на панели аккаунтов. Например, оставить только пинг и загрузку ЦП. У меню, панели и уведомлений отдельный масштаб. Уведомление можно перетащить в нужное место и сразу увидеть, как оно будет выглядеть. **Mod Menu** открывает настройки Twinly из списка модов, но для работы Twinly не требуется.

| Панель аккаунтов в игре | Настройка уведомлений с предпросмотром |
| :---: | :---: |
| ![Игровая панель двух аккаунтов](docs/hud.png) | ![Положение, масштаб и время показа уведомления](docs/notifications.png) |

<details>
<summary>Палитра, горячие клавиши и диагностика</summary>

![Цветовая палитра Twinly](docs/settings.png)

![Переключение и выбор показателей для панели аккаунтов](docs/overview/keys.jpg)

Если при переключении игра подвисает, запишите время отрисовки кадров до и после переключения в «Диагностике». Запись можно сохранить в CSV. Запись по умолчанию выключена, данные никуда не отправляются.

</details>

<a id="build"></a>

<details>
<summary>Сборка из исходников и сообщения об ошибках</summary>

Нужен **JDK 25**. В корне проекта выполните `./gradlew build` в Linux/macOS или `.\gradlew.bat build` в Windows. Готовый файл: `build/libs/twinly-1.4.0.jar`.

В [сообщении об ошибке](https://github.com/Vladimir-www23/Twinly-port-by-www23/issues) укажите версии игры и модов, а также шаги, на которых возникает ошибка. Не публикуйте папку `twinly`, коды авторизации и данные входа.

</details>

<a id="english"></a>

<details>
<summary>English overview</summary>

Twinly keeps several Minecraft sessions in one client. Leave the same account connected to a server while testing a build in a private single-player world. Switch back without reconnecting. Use the session list or **Alt + 1–9** to switch; access each player's chat, inventory, 2×2 crafting grid and built-in read-only shulker preview from the hub.

**Simple Voice Chat** stays connected in the background while Twinly mutes the session's mic and audio. Returning to that session restores its previous voice settings. Twinly also supports specific inventory gestures from **Mouse Tweaks** and **Inventory Essentials**, the **Simple Shulker Preview** icon overlay and **Chat Patches** timestamps.

Requires **Minecraft Java 26.3**, **Java 25**, **Fabric Loader 0.19.5+** and **Fabric API** for 26.3. Put the JAR in your client's `mods` folder, restart the game and press the grave accent key to open Twinly. [Build from source](#build). Follow your server's rules on multiple accounts.

</details>

## Авторы и лицензия

Порт на Fabric 26.3 и доработки: **www23**. Основано на [Twinly от Spolzer](https://github.com/SpolzerMod/twinly). Исходный код распространяется по [лицензии MIT](LICENSE), © 2026 Spolzer.

Шрифты: [Inter](https://github.com/rsms/inter) ([SIL OFL 1.1](docs/Inter-OFL.txt)), [Codicons](https://github.com/microsoft/vscode-codicons) ([CC BY 4.0](https://creativecommons.org/licenses/by/4.0/)). [Сведения об авторах и лицензиях шрифтов](src/main/resources/assets/twinly/font/licenses.txt).

Неофициальный проект. Не одобрен Mojang или Microsoft и не связан с ними.

