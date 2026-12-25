package dev.twinly.session;

import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.TimeUnit;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;

final class ChatStorageCheck {
	private static void check(boolean ok, String message) {
		if (!ok) throw new AssertionError(message);
	}

	static void run() throws Exception {
		Path sandbox = Files.createTempDirectory("twinly-disposable-chat");
		try {
			verify(sandbox);
			verifyCompletionPrivacy();
			verifyLocalRecall(sandbox.resolve("local-recall"));
			verifyWriteRecovery(sandbox.resolve("retry"));
			verifyEchoGuard();
			verifyQuotas(sandbox.resolve("budgets"));
		} finally {
			try (var paths = Files.walk(sandbox)) {
				for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
			}
		}
		System.out.println("Scoped chat: recall, privacy, restore, limits, clearing, corruption and legacy isolation OK");
	}

	private static void verifyCompletionPrivacy() {
		var late = new SuggestionsBuilder("/home North", 6).suggest("NorthTown").build();
		var live = new SuggestionsBuilder("/home N", 6).suggest("NewHome").build();
		check(SessionChat.forCursor(late, 7).isEmpty(), "late suggestion longer than the current input");
		check(SessionChat.forCursor(live, 7) == live, "valid completion was changed");
		check(SessionChat.forCursor(live, 6).isEmpty(), "completion extends beyond the cursor");
		for (String input : List.of("", "/", "/l", "/list", "/warp spawn", "/msg ", "/msg Pl_2", "/tell pla",
				"/w X", "/minecraft:msg Player", "/plugin:whisper Friend", "hi Pl", "/msg @", "/tell @s",
				"/minecraft:msg @a", "/execute as @s run warp spawn", "/say run l")) {
			check(ChatPrivacy.maySuggest(input), "missing ordinary completion: " + input);
		}
		for (String input : List.of("/l dummy", "/AuthMe:login dummy", "/register dummy", "/msg Name private text",
				"/tell Name ", "/pm Name private", "/reply hello", "/w Name /login dummy", "/account pin",
				"/plugin:msg Name body", "/plugin:msg test@example.invalid", "/login\tdummy", "/warp\n",
				"/msg @s private", "/tell @a ", "/execute run login dummy", "/execute run l dummy",
				"/minecraft:execute as @s run authme:reg dummy", "/execute run execute as @s run tell Name text",
				"/return run plugin:dm Name text", "/warp " + "x".repeat(256))) {
			check(!ChatPrivacy.maySuggest(input), "unsafe completion request");
		}
		check(ChatPrivacy.sensitive("/msg Name") && ChatPrivacy.recallScope("/msg Name") == ChatPrivacy.Scope.LIVE, "completion relaxed private recall");
	}

	private static void verifyLocalRecall(Path folder) throws Exception {
		String alice = ChatFiles.key("local A"), bob = ChatFiles.key("local B");
		String endpoint = ChatFiles.key(alice + "/server") + ".jsonl";
		var neutral = List.of("Привет", "Какой код у двери?", "Я забыл пароль", "/me улыбается");
		var whispers = List.of("/msg Test привет", "/r хорошо", "/plugin:tell Test hello", "/return run tell Test hello", "123456", "x".repeat(48), "Вот код 1024", "Надо /login ввести?", "Код подтверждения нужен?",
			"/msg Test Напиши /login", "/say Команда /register не работает");
		var inputs = new java.util.ArrayList<>(neutral);
		inputs.addAll(whispers);
		try (var files = new ChatFiles(folder)) {
			var a = new ChatRecall(files, alice, List.of());
			var b = new ChatRecall(files, bob, List.of());
			var page = files.open(endpoint, SavedChat.class, SavedChat::valid, 100);
			for (String input : inputs) {
				long at = a.remember(input);
				check(at > 0 && a.recent(false).getLast().equals(input) && a.recent(true).getLast().equals(input), "just-sent local line lost");
				check(b.recent(false).isEmpty() && b.recent(true).isEmpty(), "local input crossed accounts");
				var row = new SavedChat(at, 1, true, List.of(), input);
				check(row.valid() == neutral.contains(input), "wrong endpoint persistence policy");
				if (row.valid()) page.append(row);
			}
			a.remember(whispers.getLast());
			check(a.recent(false).equals(inputs), "chronology or adjacent duplicate collapse");
			for (String secret : List.of("/login FAKE_PASS", "/register FAKE_PASS", "код подтверждения 123456",
					"пароль: FAKE_PASS", "/msg Test пароль=FAKE_PASS")) {
				check(a.remember(secret) < 0 && !a.recent(false).contains(secret), "authentication material retained");
				check(!new SavedChat(1, 1, true, List.of(), secret).valid(), "authentication persisted");
			}
			for (int i = 0; i < 300; i++) a.remember("line " + i);
			a.restoreTyped(1, neutral.getFirst());
			check(a.recent(true).size() == 256 && a.recent(true).getFirst().equals("line 44") &&
					a.recent(true).getLast().equals("line 299"), "late restore evicted live input");
		}
		check(!Files.exists(folder.resolve("commands.jsonl")), "ordinary local text or DM in shared command file");
		try (var files = new ChatFiles(folder)) {
			var a = new ChatRecall(files, alice, List.of());
			var page = files.open(endpoint, SavedChat.class, SavedChat::valid, 100);
			page.ready().get(5, TimeUnit.SECONDS);
			for (var row : page.rows()) a.restoreTyped(row.at(), row.typed());
			check(a.recent(false).equals(neutral), "benign history lost after reopen, or whisper persisted");
		}
	}

	private static void verifyWriteRecovery(Path folder) throws Exception {
		Files.createDirectories(folder);
		String name = ChatFiles.key("retry-scope") + ".jsonl";
		Path target = folder.resolve(name);
		try (var files = new ChatFiles(folder)) {
			var page = files.open(name, SavedChat.class, SavedChat::valid, 10);
			page.ready().get(5, TimeUnit.SECONDS);
			// A non-empty directory cannot be replaced by a file, even when tests run as root.
			Files.createDirectory(target);
			Path guard = Files.writeString(target.resolve("sentinel"), "untouched");
			page.append(new SavedChat(1, 1, true, List.of(), "retry line"));
			Thread.sleep(1800); // first flush (1s) fails; no further append is issued
			check(Files.readString(guard).equals("untouched"), "failed replacement damaged target");
			Files.delete(guard);
			Files.delete(target);
			long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(7);
			while (!Files.isRegularFile(target) && System.nanoTime() < deadline) Thread.sleep(50);
			check(Files.isRegularFile(target) && Files.readString(target).contains("retry line"), "no automatic retry");
		}
	}

	private static void verifyEchoGuard() {
		var first = new ChatEchoGuard();
		var second = new ChatEchoGuard();
		long now = TimeUnit.SECONDS.toNanos(345);
		check(!first.observe("home", now), "ordinary command guarded");
		check(!first.observe("me hello", now), "public action guarded");
		check(!first.observe("return run tell Name hi", now), "private conversation is not a sign-in");
		check(first.observe("execute as @s run l Lab-Z31", now), "nested alias not armed");
		check(first.matches("returned Lab-Z31", now) && !first.matches("we run as a group", now), "only nested credential guarded");
		check(first.observe("l Lab-A7z!", now), "alias not armed");
		check(first.observe("authme:register Lab-B8y! Lab-B8y!", now), "namespaced command ignored");
		check(first.observe("verification 871243", now), "verification ignored");
		check(first.observe("email code Lab-C3", now), "mail command ignored");
		for (String line : List.of("l Lab-A7z!<--[ЗДЕСЬ]", "[12:00] [Server] (Lab-B8y!)", "err=871243.", "Lab-§cC3", "…<--[HERE]")) {
			check(first.matches(line, now), "echo not hidden");
			check(!second.matches(line, now), "guard crossed recipients");
		}
		check(!first.matches("ordinary later message @player", now + 4), "unrelated chat suppressed");
		check(!first.matches("Lab-A7z!", now + TimeUnit.SECONDS.toNanos(13)), "guard retained past expiry");
		check(first.observe("email add TestLocal@example.invalid", now), "mail guard setup");
		check(first.observe("email add xy@example.invalid", now), "short mail guard setup");
		for (String line : List.of("TESTLOCALplayerXample.invalid", "testlocal", "[server] XYPlayerXample.invalid",
			"te§cSTLocalPLAYER§axample.invalid", "testlocal@example.invalid")) {
			check(first.matches(line, now), "transformed address exposed");
			check(!second.matches(line, now), "address crossed recipients");
		}
		for (String line : List.of("xy", "TestLocality!", "xy is online", "xample.invalid xy", "normal message on same connection")) {
			check(!first.matches(line, now), "unrelated line hidden by an address fragment");
		}
		check(!first.matches("TestLocalPlayerxample.invalid", now + TimeUnit.SECONDS.toNanos(13)), "expired fragment retained");
		first.observe("password TestAgain", now);
		first.clear();
		check(!first.matches("TestAgain", now), "guard retained across connections");
		check(first.observe("login " + "a ".repeat(20), now), "overflow setup");
		check(first.matches("tail beyond bound", now), "oversized private request did not fail closed");
		check(!first.matches("unrelated", now + TimeUnit.SECONDS.toNanos(13)), "overflow did not release");
	}

	private static void verifyQuotas(Path folder) throws Exception {
		String key = ChatFiles.key("quota") + ".jsonl";
		try (var files = new ChatFiles(folder)) {
			var page = files.open(key, SavedChat.class, SavedChat::valid, 200);
			for (int i = 1; i <= 270; i++) page.append(new SavedChat(i, 1, true, List.of(), "typed " + i));
			for (int i = 1; i <= 500; i++) page.append(SavedChat.capture(270 + i, 1, false, Component.literal("body " + i), false));
			check(page.rows().size() == 456, "display traffic displaced input");
		}
		try (var lines = Files.lines(folder.resolve(key))) {
			check(lines.count() == 456, "disk quota");
		}
		try (var files = new ChatFiles(folder)) {
			var page = files.open(key, SavedChat.class, SavedChat::valid, 200);
			page.ready().get(5, TimeUnit.SECONDS);
			var rows = page.rows();
			check(rows.size() == 456 && rows.getFirst().typed().equals("typed 15")
				&& rows.get(255).typed().equals("typed 270") && rows.get(256).component().getString().equals("body 301")
				&& rows.getLast().component().getString().equals("body 500"), "separate disk quotas on restart");
			for (int i = 1; i <= 500; i++) page.append(new SavedChat(770 + i, 1, true, List.of(), "more " + i));
			check(page.rows().size() == 456 && page.rows().getFirst().component().getString().equals("body 301"), "input displaced display");
		}
		try (var files = new ChatFiles(folder)) {
			var page = files.open(key, SavedChat.class, SavedChat::valid, 3);
			page.ready().get(5, TimeUnit.SECONDS);
			var rows = page.rows();
			check(rows.size() == 259 && rows.getFirst().component().getString().equals("body 498")
				&& rows.get(3).typed().equals("more 245"), "smaller display quota was not respected on reload");
		}
	}

	private static void verify(Path sandbox) throws Exception {
		Path folder = sandbox.resolve("twinly/chat");
		Path old = sandbox.resolve("command_history.txt");
		Path cp = Files.createDirectories(sandbox.resolve("logs")).resolve("chatlog.json");
		String dummy = "PRIVATE_DUMMY";
		List<String> vanilla = List.of("/old", "/login " + dummy, "/old");
		Files.write(old, vanilla);
		String previous = "{\"history\":[\"/old\",\"/login " + dummy + "\"],\"messages\":[\"legacy\"]}";
		Files.writeString(cp, previous);
		String first = ChatFiles.key("a"), second = ChatFiles.key("b");
		String keyA = ChatFiles.key(first + "/world-1") + ".jsonl", keyB = ChatFiles.key(first + "/world-2") + ".jsonl";
		try (var files = new ChatFiles(folder)) {
			var a = new ChatRecall(files, first, vanilla);
			var same = new ChatRecall(files, first, vanilla);
			var b = new ChatRecall(files, second, vanilla);
			for (String cmd : List.of("/l", "/LOGIN", "/login", "/AuthMe:login", "//reg", "/register", "/changepassword",
				"§a/l", "\"/l", "/signup", "/sign-in", "/authcode", "/tfa", "/verification", "/email code", "/email add", "/email recovery", "/2FA", "/token", "/set password",
				"/account", "/discord link", "/captcha", "/execute run login", "/key --token=")) {
				String text = cmd + " " + dummy;
				check(a.remember(text) == -1, "private command in recall: " + cmd);
				check(SavedChat.capture(1, 1, false, Component.literal("[12:00] <A> " + text), true) == null, "private echo saved: " + cmd);
			}
			check(ChatPrivacy.sensitive("Player <name@example.invalid>"), "address in visible text");
			check(!ChatPrivacy.sensitive("Hello @Player"), "mention over-filtered");
			check(a.remember("/home") > 0, "missing ordinary command");
			a.remember("/home");
			a.remember("typed only here");
			b.remember("/spawn");
			check(a.recent(false).equals(List.of("/old", "/home", "typed only here", "/spawn")), "shared merge");
			check(b.recent(false).equals(List.of("/old", "/home", "/spawn")), "typed leaked");
			check(a.recent(true).equals(List.of("/home", "typed only here")), "private view");
			check(same.recent(true).equals(List.of("/home")), "same identity command view");
			check(b.recent(true).equals(List.of("/spawn")), "second owner view");
			check(a.recent(false).getLast().equals("/spawn"), "mode lost origin");
			var page = files.open(keyA, SavedChat.class, SavedChat::valid, 3);
			var comp = Component.empty().append(Component.literal("[01:02] "))
				.append(Component.literal("hello").setStyle(Style.EMPTY.withBold(true)
					.withClickEvent(new ClickEvent.SuggestCommand("/login " + dummy)).withInsertion(dummy)))
				.append(Component.literal(" (x2)"));
			SavedChat line = SavedChat.capture(1, 4, false, comp, true);
			check(line != null && line.component().getString().equals("[01:02] hello (x2)"), "style flatten");
			for (int i = 2; i <= 4; i++) page.append(SavedChat.capture(i, 4, false, Component.literal("body" + i), false));
			page.append(line);
			check(page.rows().size() == 3 && files.open(keyA, SavedChat.class, SavedChat::valid, 3) == page, "limit/reconnect");
			check(files.open(keyB, SavedChat.class, SavedChat::valid, 3).rows().isEmpty(), "endpoint leak");
		}
		for (String file : List.of(keyA, "commands.jsonl")) {
			check(!Files.readString(folder.resolve(file)).contains(dummy), "secret in archive");
		}
		try (var files = new ChatFiles(folder)) {
			var commands = files.open("commands.jsonl", ChatRecall.Input.class, ChatRecall.Input::valid, 256);
			commands.ready().get(5, TimeUnit.SECONDS);
			var a = new ChatRecall(files, first, Files.readAllLines(old));
			check(a.recent(false).equals(List.of("/old", "/home", "/spawn")), "legacy duplicate or missing restore");
			check(a.recent(true).equals(List.of("/home")), "private origin lost on reload");
			var page = files.open(keyA, SavedChat.class, SavedChat::valid, 3);
			page.ready().get(5, TimeUnit.SECONDS);
			check(page.rows().size() == 3, "lost messages on reload");
			var line = page.rows().getLast().component();
			var style = line.getSiblings().get(1).getSiblings().getFirst().getStyle();
			check(style.isBold() && style.getClickEvent() == null && style.getInsertion() == null, "unsafe restored style");
			files.clear(false);
			files.clear(true);
			check(a.recent(true).isEmpty() && page.rows().isEmpty(), "clear cache");
		}
		check(!Files.exists(folder.resolve(keyA)) && !Files.exists(folder.resolve("commands.jsonl")), "clear disk");
		Files.writeString(folder.resolve(keyB), "{bad");
		try (var files = new ChatFiles(folder)) {
			var page = files.open(keyB, SavedChat.class, SavedChat::valid, 3);
			page.ready().get(5, TimeUnit.SECONDS);
			page.append(SavedChat.capture(1, 1, false, Component.literal("new"), false));
		}
		check(Files.readString(folder.resolve(keyB)).equals("{bad"), "corrupt history overwritten");
		check(Files.readAllLines(old).equals(vanilla) && Files.readString(cp).equals(previous), "legacy file modified");
	}
}
