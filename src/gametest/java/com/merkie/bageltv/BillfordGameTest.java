package com.merkie.bageltv;

import com.merkie.bageltv.ui.Route;
import com.merkie.bageltv.ui.TerminalScreen;
import com.merkie.bageltv.view.BillfordView;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.time.LocalDate;

import static com.merkie.bageltv.Harness.require;

/**
 * Billford's view: the rail opens it, the trade he offers now sits above a calendar of his days, a day opens the item
 * he gives, a day in crate keys opens nothing, a day the bot did not read is unknown even when the trade before it
 * was still read then, the loop fills the days to come, the arrows page the months, and a market with one recorded
 * trade shows just that one.
 */
public final class BillfordGameTest implements FabricClientGameTest {
    @Override
    public void runTest(ClientGameTestContext context) {
        Harness.run(context, "BillfordGameTest", harness -> {
            harness.open();
            harness.click(context.computeOnClient(client -> Harness.screen(client).rail(Route.Kind.BILLFORD)));
            harness.settle();
            require(TerminalScreen.route().kind() == Route.Kind.BILLFORD, "The rail opens Billford");
            require(FakeApi.requests().stream().anyMatch(request -> request.path().equals("/v1/billford")),
                    "The view asks for his trades");
            BillfordView view = harness.view(BillfordView.class);
            require(harness.mark("billford:verdict") != null, "The trade he offers now has a verdict");
            harness.move(harness.mark("billford:By AH sales"));
            harness.shot("billford-rating-hover");

            LocalDate today = context.computeOnClient(client -> view.today());
            // The fake's days, counted back from today: a ten-day loop whose sixth day is never read, and day 12 missed
            require(trade(context, view, today).equals("oak_log"), "Today is the trade he offers now");
            require(!context.computeOnClient(client -> view.day(today).expected()), "Today's trade was read");
            require(trade(context, view, today.minusDays(5)).equals("?"),
                    "A day not read is unknown, though the trade before it was read until it ended");
            require(trade(context, view, today.minusDays(6)).equals("gold_ingot"), "The trade before it keeps its own day");
            require(trade(context, view, today.minusDays(12)).equals("?"), "A day the bot missed is unknown");
            require(trade(context, view, today.minusDays(40)).equals("none"), "Before records began there is nothing");
            require(trade(context, view, today.plusDays(1)).startsWith("tripwire_hook"), "Tomorrow is what the loop says");
            require(context.computeOnClient(client -> view.day(today.plusDays(1)).expected()), "Tomorrow is expected");
            require(trade(context, view, today.plusDays(5)).equals("?"), "A day of the loop never read is unknown");
            require(trade(context, view, today.plusDays(13)).equals("obsidian"), "The loop runs on past one turn");

            int[] yesterday = day(harness, view, today.minusDays(1));
            harness.move(yesterday);
            harness.shot("billford-row-hover");
            harness.click(yesterday);
            harness.settle();
            require(TerminalScreen.route().equals(Route.item("diamond")), "A day opens the item he gives: "
                    + TerminalScreen.route());

            // Nine days back is 75 Common Keys for a Gold Key: keys are a balance, so the day opens no item
            harness.go(Route.of(Route.Kind.BILLFORD));
            harness.settle();
            BillfordView again = harness.view(BillfordView.class);
            int[] keys = day(harness, again, today.minusDays(9));
            harness.move(keys);
            harness.shot("billford-keys-hover");
            harness.click(keys);
            harness.settle();
            require(TerminalScreen.route().kind() == Route.Kind.BILLFORD, "A trade in crate keys opens no item: "
                    + TerminalScreen.route());
            harness.move(day(harness, again, today.minusDays(5)));
            harness.shot("billford-unknown-hover");

            LocalDate shown = context.computeOnClient(client -> again.shown());
            harness.click(harness.mark("billford:next"));
            harness.settle();
            require(context.computeOnClient(client -> again.shown()).equals(shown.plusMonths(1)),
                    "The arrow shows the next month");
            harness.shot("billford-next-month");

            FakeApi.mode = FakeApi.Mode.SPARSE;
            harness.context().runOnClient(client -> com.merkie.bageltv.data.Api.clear());
            harness.go(Route.of(Route.Kind.BILLFORD));
            harness.park();
            harness.shot("sparse-billford");
            FakeApi.mode = FakeApi.Mode.DENSE;
        });
    }

    /** What the calendar holds on a date: the first item he takes, "?" when unknown, "none" for nothing. */
    private static String trade(ClientGameTestContext context, BillfordView view, LocalDate date) {
        return context.computeOnClient(client -> {
            BillfordView.Day day = view.day(date);
            return day == null ? "none" : day.trade() == null ? "?" : day.trade().give.getFirst().item;
        });
    }

    /** Where a date's cell is, after paging to its month. */
    private static int[] day(Harness harness, BillfordView view, LocalDate date) {
        LocalDate month = date.withDayOfMonth(1), shown;
        while (!(shown = harness.context().computeOnClient(client -> view.shown())).equals(month)) {
            harness.click(harness.mark(shown.isAfter(month) ? "billford:previous" : "billford:next"));
            harness.settle();
        }
        return harness.mark("billford:" + date);
    }
}
