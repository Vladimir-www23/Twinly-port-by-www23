package dev.twinly.ui;

import com.google.gson.Gson;
import dev.twinly.SessionInfoField;
import dev.twinly.TwinlyConfig;
import dev.twinly.account.Account;
import dev.twinly.session.Session;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;

/** Offline regression checks. Does not initialize a client, open a connection or write the user's settings. */
public final class SessionInfoCheck {
	private static void check(boolean value, String context) {
		if (!value) throw new AssertionError(context);
	}

	public static void main(String[] args) throws Exception {
		Gson gson = new Gson();
		TwinlyConfig old = gson.fromJson("{\"hubScalePercent\":125}", TwinlyConfig.class);
		check(old.hubScalePercent == 125, "earlier config");
		check(old.sessionTooltip.contains("CPU") && old.sessionDetails.contains("CHUNKS"), "default fields");
		check(old.sessionDetails != old.sessionTooltip, "independent sets");
		check(old.sessionDetails.containsAll(java.util.Set.of("ARMOR", "OFFHAND", "HOTBAR", "INVENTORY")), "new installs show the survival grid");
		TwinlyConfig prior = gson.fromJson("{\"sessionDetails\":[\"CPU\",\"HOTBAR\"]}", TwinlyConfig.class);
		check(prior.sessionDetails.equals(java.util.Set.of("CPU", "HOTBAR")), "existing field choices retained");
		old.sessionTooltip.clear();
		old.sessionTooltip.add("CHUNKS");
		old.sessionDetails.remove("CHUNKS");
		old.sessionDetails.add("INVENTORY");
		old.sessionDetails.add("FUTURE_FIELD");
		TwinlyConfig roundTrip = gson.fromJson(gson.toJson(old), TwinlyConfig.class);
		check(SessionInfoField.selected(roundTrip.sessionTooltip, false).equals(EnumSet.of(SessionInfoField.CHUNKS)), "hover only");
		check(!SessionInfoField.selected(roundTrip.sessionDetails, false).contains(SessionInfoField.CHUNKS), "details independent");
		var before = new HashSet<>(roundTrip.sessionDetails);
		check(SessionInfoField.selected(roundTrip.sessionDetails, true).equals(EnumSet.allOf(SessionInfoField.class)), "all overrides hidden");
		check(roundTrip.sessionDetails.equals(before), "full disclosure does not modify preferences");
		check(SessionInfoField.selected(java.util.Set.of(), false).isEmpty(), "all fields can be off");
		check(new SessionInfoView(310, true, true).height() + 18 <= 232, "tooltip fits 320 x 240 at 100% selection");
		check(old.sessionPins.equals(SessionInfoField.defaultPins()), "old config gets two pins");
		var ui = TwinlyConfig.get();
		var savedDetails = ui.sessionDetails;
		var savedPins = ui.sessionPins;
		try {
			ui.sessionDetails = new HashSet<>();
			ui.sessionPins = SessionInfoField.defaultPins();
			check(new SessionInfoView(236, false, true).height() > new SessionInfoView(236, false, false).height(), "compact scroll extent");
			check(new SessionInfoView.Pins(236).height() == 11, "default pins fit one narrow row");
			SessionInfoField.CPU.togglePin(ui.sessionPins);
			SessionInfoField.CHUNK_MEMORY.togglePin(ui.sessionPins);
			check(new SessionInfoView.Pins(236).height() == 0, "empty pins leave no row");
			for (SessionInfoField field : SessionInfoField.values()) field.togglePin(ui.sessionPins);
			check(ui.sessionPins.size() == 15, "pin only numeric fields");
			check(new SessionInfoView.Pins(236).height() == 88, "many pins wrap in compact view");
			check(new SessionInfoView.Pins(484).height() < 88, "wide view reflows");
			check(ui.sessionDetails.isEmpty() && ui.sessionTooltip.equals(SessionInfoField.defaults(true)), "pin isolation");
			check(!ui.hudCpu && !ui.hudChunks && !ui.hudPackets, "pins do not change HUD");
			ui.sessionPins.add("INVENTORY");
			ui.sessionPins.add("FUTURE_FIELD");
			var restored = gson.fromJson(gson.toJson(ui), TwinlyConfig.class);
			check(SessionInfoField.pinned(restored.sessionPins).size() == 15, "ignore invalid pins");
			SessionInfoField.BUFFER.togglePin(restored.sessionPins);
			check(!SessionInfoField.pinned(restored.sessionPins).contains(SessionInfoField.BUFFER), "unpin one numeric metric");
		} finally {
			ui.sessionDetails = savedDetails;
			ui.sessionPins = savedPins;
		}
		Account account = new Account("local", Account.Type.OFFLINE, "Test", UUID.randomUUID());
		var ctor = Session.class.getDeclaredConstructors()[0];
		ctor.setAccessible(true);
		Session first = (Session) ctor.newInstance(account, null, null, null, true);
		Session second = (Session) ctor.newInstance(account, null, null, null, true);
		Session third = (Session) ctor.newInstance(account, null, null, null, true);
		check(first.loadMetrics().bufferedBlockBytes() == 0 && first.loadMetrics().chunkBytes() == 0, "empty queue sampling");
		check(first.loadMetrics().equals(first.loadMetrics()), "same measurement window");
		ArrayList<HubAccountsTab.Row> rows = new ArrayList<>();
		HubAccountsTab.addRows(rows, account, List.of());
		check(rows.size() == 1 && rows.getFirst().kind() == HubAccountsTab.Kind.SINGLE && rows.getFirst().session() == null, "offline row");
		rows.clear();
		HubAccountsTab.addRows(rows, account, List.of(first));
		check(rows.size() == 1 && rows.getFirst().kind() == HubAccountsTab.Kind.SINGLE && rows.getFirst().session() == first, "single connection");
		rows.clear();
		List<Session> ordered = List.of(second, first, third);
		HubAccountsTab.addRows(rows, account, ordered);
		check(rows.size() == 4 && rows.getFirst().kind() == HubAccountsTab.Kind.HEADER && rows.getFirst().session() == null, "dedicated nickname header");
		for (int i = 0; i < ordered.size(); i++) {
			HubAccountsTab.Row row = rows.get(i + 1);
			check(row.account() == account && row.kind() == HubAccountsTab.Kind.SERVER && row.session() == ordered.get(i), "exact connection " + i);
		}
		System.out.println("SESSION_FIELDS_GROUPS_PASS");
	}
}
