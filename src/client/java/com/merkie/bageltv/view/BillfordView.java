package com.merkie.bageltv.view;

import com.merkie.bageltv.Fmt;
import com.merkie.bageltv.data.Api;
import com.merkie.bageltv.data.Models;
import com.merkie.bageltv.data.Models.BillfordItem;
import com.merkie.bageltv.data.Models.BillfordTrade;
import com.merkie.bageltv.ui.Icon;
import com.merkie.bageltv.ui.Theme;
import com.merkie.bageltv.ui.Ui;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Billford, the trader behind /billford: the trade he offers now and when it changes, then his days as a calendar,
 * a month at a time. He changes his trade once a day at the same time, so a day here runs from one change to the next
 * and is named by the date it starts on. Every trade lasts one day: a trade the records show for two days fills only
 * its first, and a day with no trade read shows "?". Days still to come show what his loop says, once his trades have
 * been seen to come round again. Each trade is rated twice, by what the two sides are worth to /sell and by what they
 * sell for on the auction house, at the prices of the trade's own time. The two can disagree, so neither is folded
 * into the other. A trade in crate keys moves the player's key balance; a key is not an item, so it has no price, no
 * item page and no rating.
 */
public final class BillfordView extends View {
    /** The least width of the column for the trade he offers now. */
    private static final int SIDE = 190;
    private static final long DAY = 86400;
    private static final String[] WEEKDAYS = {"Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat"};

    /** One of his days, counted from {@link #anchor}: its trade, or null when unknown; expected when the loop says it. */
    public record Day(long index, long start, BillfordTrade trade, boolean expected) {}

    /** The month shown, counted from the one he trades in now. */
    private int month;
    private Models.Billford indexed;
    /** A change of trade; his days are counted from it. */
    private long anchor;
    /** The first day read. */
    private long first;
    /** The last day the server says anything about. */
    private long last;
    private final Map<Long, BillfordTrade> read = new HashMap<>(), loop = new HashMap<>();

    /** Both sides in words: "64 Quartz Block for 64 Pointed Dripstone". */
    private static String words(BillfordTrade trade) {
        StringBuilder text = new StringBuilder();
        for (List<BillfordItem> items : List.of(trade.give, trade.get)) {
            if (!text.isEmpty()) text.append(" for ");
            for (int i = 0; i < items.size(); i++) {
                text.append(i > 0 ? " + " : "").append(Fmt.count(items.get(i).qty)).append(' ').append(items.get(i).label());
            }
        }
        return text.toString();
    }

    /** Whether a trade gives back more than it takes. The two kinds of price each get a say. */
    static String verdict(BillfordTrade trade) {
        Double worth = trade.worthRatio, ah = trade.ahRatio;
        if (worth == null && ah == null) return "-";
        if (worth == null || ah == null || worth >= 1 == ah >= 1) {
            return (worth != null ? worth : ah) >= 1 ? "Worth it" : "Not worth it";
        }
        return worth >= 1 ? "Only by worth" : "Only by AH sales";
    }

    private static int verdictColor(BillfordTrade trade) {
        return switch (verdict(trade)) {
            case "Worth it" -> Theme.UP;
            case "Not worth it" -> Theme.DOWN;
            case "-" -> Theme.FAINT;
            default -> Theme.WARN;
        };
    }

    private static int color(Double ratio) {
        return ratio == null ? Theme.FAINT : ratio >= 1 ? Theme.UP : Theme.DOWN;
    }

    /**
     * One side of a trade in a row 18 px tall: each item's icon, count and name. With links, a name opens its
     * item. Returns the width drawn.
     */
    private static int side(Ui ui, List<BillfordItem> items, int x, int y, int room, boolean links) {
        int cx = x;
        for (int i = 0; i < items.size(); i++) {
            BillfordItem item = items.get(i);
            if (i > 0) cx += ui.text("+", cx, y + 6, Theme.FAINT) + 5;
            String label = ui.fit(Fmt.count(item.qty) + " " + item.label(), Math.max(20, x + room - cx - 20));
            int width = 20 + ui.width(label);
            boolean over = links && !item.key && ui.click(cx, y, width, 18, () -> ui.nav.item(item.item));
            ui.item(item.item, cx, y + 1);
            ui.text(label, cx + 20, y + 6, over ? Theme.ACCENT : Theme.TEXT);
            if (over) ui.hline(cx + 20, y + 14, width - 21, Theme.ACCENT);
            cx += width + 6;
            if (cx >= x + room) break;
        }
        return cx - 6 - x;
    }

    private static List<String> tip(Day day) {
        List<String> lines = new ArrayList<>();
        BillfordTrade trade = day.trade;
        lines.add((day.expected && trade != null ? "Expected " : "") + Fmt.dayClock(day.start) + " to "
                + Fmt.dayClock(day.start + DAY));
        if (trade == null) {
            lines.add(day.expected ? "Not recorded last time" : "Not recorded");
            return lines;
        }
        for (BillfordItem item : trade.give) lines.add("Give " + Fmt.countExact(item.qty) + " " + item.label()
                + "\t" + prices(item));
        for (BillfordItem item : trade.get) lines.add("Get " + Fmt.countExact(item.qty) + " " + item.label()
                + "\t" + prices(item));
        if (trade.worthRatio != null) lines.add("By worth\t" + Fmt.moneyExact(trade.giveWorth) + " for "
                + Fmt.moneyExact(trade.getWorth));
        if (trade.ahRatio != null) lines.add("By AH sales\t" + Fmt.moneyExact(trade.giveAh) + " for "
                + Fmt.moneyExact(trade.getAh));
        if (!verdict(trade).equals("-")) lines.add("Verdict\t" + verdict(trade));
        return lines;
    }

    /** An item's two prices each, as they were when its trade was last seen, or today's for a trade still to come. */
    private static String prices(BillfordItem item) {
        if (item.key) return "key balance, no price";
        return "worth " + (item.worth == null ? "-" : Fmt.moneyExact(item.worth)) + ", AH sales "
                + (item.ah == null ? "-" : Fmt.moneyExact(item.ah));
    }

    @Override
    public void render(Ui ui, int x, int y, int w, int h) {
        Api.Query<Models.Billford> query = Api.get("/v1/billford", Models.Billford.class);
        long now = System.currentTimeMillis() / 1000;
        String note = query.data == null || query.data.checkedAt == null ? null
                : now - query.data.checkedAt < 5 ? "Read in game just now"
                : "Read in game " + Fmt.ago(query.data.checkedAt, now) + " ago";
        int tx = Parts.title(ui, "Billford", note, x, y);
        if (query.loading) ui.spinner(tx, y + 5);
        int top = y + Parts.TOP;
        if (!ui.ready(query, x, top, w, y + h - top)) return;
        index(query.data);
        if (read.isEmpty()) {
            ui.textCenter("No trades recorded yet", x + w / 2, top + 20, Theme.FAINT);
            return;
        }
        BillfordTrade current = query.data.trades.getFirst().to == null ? query.data.trades.getFirst() : null;
        List<BillfordTrade> upcoming = query.data.upcoming == null ? List.of() : query.data.upcoming;
        // The trade he offers now gets a column beside the calendar, unless that leaves the squares too small.
        boolean column = current != null && w - SIDE - Parts.GAP >= 7 * 46;
        int used = calendar(ui, x, top, column ? w - SIDE - Parts.GAP : w, y + h - top, now,
                column ? null : query.data.changesAt);
        if (column) current(ui, current, upcoming.isEmpty() ? null : upcoming.getFirst(), query.data.changesAt,
                x + used + Parts.GAP * 2, top, w - used - Parts.GAP * 2, now);
    }

    /** Puts each trade on its day. Days are counted from a change of trade, so day 0 starts at {@link #anchor}. */
    private void index(Models.Billford data) {
        if (data == indexed) return;
        indexed = data;
        read.clear();
        loop.clear();
        List<BillfordTrade> trades = data.trades == null ? List.of() : data.trades;
        if (trades.isEmpty()) return;
        anchor = data.changesAt != null ? data.changesAt : trades.getFirst().from;
        // A trade is first read within minutes of its change; the hour of slack keeps one read across a daylight
        // saving shift on its own day. A newer trade wins a day two claim.
        first = Long.MAX_VALUE;
        for (BillfordTrade trade : trades.reversed()) {
            long day = Math.floorDiv(trade.from - anchor + 3600, DAY);
            read.put(day, trade);
            first = Math.min(first, day);
        }
        last = Collections.max(read.keySet());
        for (BillfordTrade trade : data.upcoming == null ? List.<BillfordTrade>of() : data.upcoming) {
            long day = Math.floorDiv(trade.from - anchor + 3600, DAY);
            loop.put(day, trade);
            last = Math.max(last, day);
        }
    }

    /**
     * What a day holds: the trade read on it, else what the loop says, else unknown (a null trade). Null for a day
     * before records began, or one to come that nothing is known about.
     */
    private Day day(long index, long today) {
        long start = anchor + index * DAY;
        if (read.containsKey(index)) return new Day(index, start, read.get(index), false);
        if (loop.containsKey(index)) return new Day(index, start, known(loop.get(index)), true);
        if (index < first) return null;
        if (index <= today) return new Day(index, start, null, false);
        Integer period = indexed.period;
        if (period == null || period <= 0) return index <= last ? new Day(index, start, null, true) : null;
        // Past the server's one turn of the loop: the same day of the loop as the last time it was read.
        for (long back = index - period; back >= first; back -= period) {
            BillfordTrade trade = read.containsKey(back) ? read.get(back) : known(loop.get(back));
            if (trade != null) return new Day(index, start, trade, true);
        }
        return new Day(index, start, null, true);
    }

    /** A trade, or null for a day of the loop that was never read (no items). */
    private static BillfordTrade known(BillfordTrade trade) {
        return trade == null || trade.give == null || trade.give.isEmpty() ? null : trade;
    }

    /** Today's day: the one the clock is in. */
    private long today(long now) {
        return Math.floorDiv(now - anchor, DAY);
    }

    /** The day that starts on a date, if any. */
    private long index(LocalDate date, long today) {
        return today + date.toEpochDay() - Fmt.date(anchor + today * DAY).toEpochDay();
    }

    /** The date his day today started on, for tests. */
    public LocalDate today() {
        return Fmt.date(anchor + today(System.currentTimeMillis() / 1000) * DAY);
    }

    /** The first of the month shown, for tests. */
    public LocalDate shown() {
        return today().withDayOfMonth(1).plusMonths(month);
    }

    /** What the calendar holds on a date, for tests. */
    public Day day(LocalDate date) {
        long today = today(System.currentTimeMillis() / 1000);
        return day(index(date, today), today);
    }

    private static int months(LocalDate from, LocalDate to) {
        return (to.getYear() - from.getYear()) * 12 + to.getMonthValue() - from.getMonthValue();
    }

    /**
     * A month of his days as a wall calendar: the month's name, then a square for each date, weeks from Sunday, with
     * arrows to the months before and after that hold any. Without a column for the trade he offers now, the time to
     * his next change sits beside the month's name. Returns the width drawn.
     */
    private int calendar(Ui ui, int x, int y, int w, int h, long now, Long changesAt) {
        long today = today(now);
        LocalDate thisMonth = Fmt.date(anchor + today * DAY).withDayOfMonth(1);
        int min = months(thisMonth, Fmt.date(anchor + first * DAY));
        int max = indexed.period != null ? 1 : Math.max(0, months(thisMonth, Fmt.date(anchor + last * DAY)));
        month = Math.clamp(month, min, max);
        LocalDate shown = thisMonth.plusMonths(month);
        int lead = shown.getDayOfWeek().getValue() % 7, weeks = (lead + shown.lengthOfMonth() + 6) / 7;
        int head = 22, names = 12, gap = 2;
        int size = Math.max(16, Math.min((w + gap) / 7, (h - head - names + gap) / weeks) - gap);
        int width = 7 * (size + gap) - gap;
        int tx = x + 1;
        ui.textScaled(Fmt.monthName(shown), tx, y + 3, 2, Theme.TEXT);
        tx += 2 * ui.width(Fmt.monthName(shown) + " ");
        ui.textScaled(String.valueOf(shown.getYear()), tx, y + 3, 2, Theme.MUTED);
        tx += 2 * ui.width(String.valueOf(shown.getYear())) + 10;
        int arrows = x + width - 27;
        if (changesAt != null && changesAt > now) {
            String change = "Changes in " + Fmt.duration(changesAt - now);
            if (tx + ui.width(change) < arrows - 6) ui.text(change, tx, y + 8, Theme.MUTED);
        }
        ui.iconButton(Icon.BACK, arrows, y + 4, 13, 13, false, month > min, "Previous month", () -> month--);
        ui.iconButton(Icon.FORWARD, arrows + 14, y + 4, 13, 13, false, month < max, "Next month", () -> month++);
        ui.mark("billford:previous", arrows + 6, y + 10);
        ui.mark("billford:next", arrows + 20, y + 10);
        for (int c = 0; c < 7; c++) {
            ui.textCenter(WEEKDAYS[c], x + c * (size + gap) + size / 2, y + head + 1, Theme.FAINT);
        }
        // A date's day: the one that starts on it (a daylight saving shift can leave a date none, or two).
        Map<LocalDate, Long> days = new HashMap<>();
        long from = index(shown, today) - 1;
        for (long index = from; index <= from + shown.lengthOfMonth() + 2; index++) {
            LocalDate date = Fmt.date(anchor + index * DAY);
            if (date.getMonthValue() == shown.getMonthValue()) days.put(date, index);
        }
        int gy = y + head + names;
        for (int n = 0; n < shown.lengthOfMonth(); n++) {
            int slot = lead + n;
            LocalDate date = shown.plusDays(n);
            Long index = days.get(date);
            square(ui, date, index == null ? null : day(index, today), today,
                    x + slot % 7 * (size + gap), gy + slot / 7 * (size + gap), size);
        }
        return width;
    }

    /**
     * One date's square: its number, the trade as what he takes over what he gives, and a strip along the bottom in
     * the verdict's color. "?" when the trade is unknown; just the number when the date is outside what is known.
     */
    private void square(Ui ui, LocalDate date, Day day, long today, int x, int y, int size) {
        boolean now = day != null && day.index == today;
        BillfordTrade trade = day == null ? null : day.trade;
        boolean link = trade != null && !trade.get.isEmpty() && !trade.get.getFirst().key;
        boolean over = link ? ui.click(x, y, size, size, () -> ui.nav.item(trade.get.getFirst().item))
                : day != null && ui.hover(x, y, size, size);
        int fill = over ? Theme.HOVER : now ? Theme.SELECTED : day == null ? Theme.BG
                : day.index < today ? Theme.PANEL : Theme.RAISED;
        ui.box(x, y, size, size, fill, now ? Theme.ACCENT : day == null ? Theme.GRID_STRONG : Theme.BORDER);
        if (over) ui.tip(tip(day));
        ui.mark("billford:" + date, x + size / 2, y + size / 2);
        int number = now ? Theme.ACCENT : day == null ? Theme.FAINT : day.index < today ? Theme.MUTED : Theme.TEXT;
        ui.text(String.valueOf(date.getDayOfMonth()), x + 4, y + 3, number);
        if (now && size >= 40) ui.textRight("Now", x + size - 3, y + 3, Theme.ACCENT);
        if (day == null) return;
        if (trade == null) {
            int scale = size >= 30 ? 2 : 1;
            ui.textScaled("?", x + size / 2 - scale * ui.width("?") / 2, y + 11 + (size - 15 - 7 * scale) / 2, scale,
                    Theme.FAINT);
            return;
        }
        if (size >= 44) lines(ui, trade, x, y + 11 + (size - 15 - 33) / 2, size);
        if (!verdict(trade).equals("-")) ui.fill(x + 2, y + size - 4, size - 4, 2, verdictColor(trade));
    }

    /** A trade in two lines, what he takes over what he gives, each item's count beside its icon, the icons lined up. */
    private static void lines(Ui ui, BillfordTrade trade, int x, int y, int size) {
        int arrow = Icon.FORWARD.width + 3, room = size - 6;
        boolean giveCounts = line(ui, trade.give, 0, 0, true, false) <= room;
        boolean getCounts = arrow + line(ui, trade.get, 0, 0, true, false) <= room;
        int give = line(ui, trade.give, 0, 0, giveCounts, false), get = arrow + line(ui, trade.get, 0, 0, getCounts, false);
        int right = x + (size + Math.min(room, Math.max(give, get))) / 2;
        ui.clip(x + 2, y, size - 4, 33);
        line(ui, trade.give, right - give, y, giveCounts, true);
        ui.icon(Icon.FORWARD, right - get, y + 22, Theme.MUTED);
        line(ui, trade.get, right - get + arrow, y + 17, getCounts, true);
        ui.unclip();
    }

    /** One side in a line 16 px tall: each item's count (when asked for) and icon. Returns its width. */
    private static int line(Ui ui, List<BillfordItem> items, int x, int y, boolean counts, boolean draw) {
        int cx = x;
        for (int i = 0; i < items.size(); i++) {
            if (i > 0) cx += (draw ? ui.text("+", cx + 1, y + 5, Theme.FAINT) : ui.width("+")) + 3;
            if (counts) {
                String count = Fmt.count(items.get(i).qty);
                cx += (draw ? ui.text(count, cx, y + 5, Theme.TEXT) : ui.width(count)) + 1;
            }
            if (draw) ui.item(items.get(i).item, cx, y);
            cx += 16;
        }
        return cx - x;
    }

    /**
     * The trade he offers now, in a column: each item he takes and gives, how long until it changes and what the loop
     * says comes after it, how each kind of price rates it and the verdict. Under it, what the colors of the strips
     * on the squares mean.
     */
    private void current(Ui ui, BillfordTrade trade, BillfordTrade next, Long changesAt, int x, int y, int w,
                         long now) {
        boolean ahead = changesAt != null && next != null && !next.give.isEmpty();
        int height = 14 + 4 + 18 * (trade.give.size() + trade.get.size()) + 9 + 4 + (changesAt != null ? 11 : 0)
                + (ahead ? 11 : 0) + 4 + 3 * 27 + 2 * Parts.GAP + 6;
        int ry = Parts.card(ui, x, y, w, height, "Trading now") + 4;
        for (BillfordItem item : trade.give) {
            side(ui, List.of(item), x + 6, ry, w - 12, true);
            ry += 18;
        }
        ui.icon(Icon.DOWN, x + 10, ry - 2, Theme.MUTED);
        ry += 9;
        for (BillfordItem item : trade.get) {
            side(ui, List.of(item), x + 6, ry, w - 12, true);
            ry += 18;
        }
        ry += 4;
        if (changesAt != null) {
            // The bot reads him every five minutes, so right after a change the trade shown is still the old one.
            String change = changesAt > now ? "Changes in " + Fmt.duration(changesAt - now) : "Changed since it was read";
            int used = ui.text(change, x + 6, ry, changesAt > now ? Theme.MUTED : Theme.WARN);
            ui.mark("billford:changes", x + 6 + used / 2, ry + 3);
            ry += 11;
        }
        if (ahead) {
            ui.text(ui.fit("Next: " + words(next), w - 12), x + 6, ry, Theme.FAINT);
            ry += 11;
        }
        ry += 4;
        rating(ui, x + 6, ry, w - 12, "By worth", trade.worthRatio, trade.giveWorth, trade.getWorth);
        ry += 27 + Parts.GAP;
        rating(ui, x + 6, ry, w - 12, "By AH sales", trade.ahRatio, trade.giveAh, trade.getAh);
        ry += 27 + Parts.GAP;
        ui.box(x + 6, ry, w - 12, 27, Theme.RAISED, Theme.BORDER);
        ui.text("Verdict", x + 11, ry + 4, Theme.FAINT);
        ui.text(ui.fit(verdict(trade), w - 20), x + 11, ry + 15, verdictColor(trade));
        ui.mark("billford:verdict", x + w / 2, ry + 13);
        int ly = y + height + 8;
        String[] labels = {"Worth it", "Only by worth or AH sales", "Not worth it"};
        int[] colors = {Theme.UP, Theme.WARN, Theme.DOWN};
        for (int i = 0; i < labels.length; i++, ly += 11) {
            ui.fill(x + 2, ly + 2, 10, 2, colors[i]);
            ui.text(labels[i], x + 17, ly, Theme.MUTED);
        }
    }

    /** One kind of price's say: get over give, with the two totals behind it. */
    private static void rating(Ui ui, int x, int y, int w, String label, Double ratio, Double give, Double get) {
        ui.box(x, y, w, 27, Theme.RAISED, Theme.BORDER);
        ui.mark("billford:" + label, x + w / 2, y + 13);
        ui.text(label, x + 5, y + 4, Theme.FAINT);
        int used = ui.text(Fmt.ratio(ratio), x + 5, y + 15, color(ratio));
        if (ratio == null) return;
        String totals = Fmt.money(give) + " for " + Fmt.money(get);
        if (used + ui.width(totals) + 14 <= w) ui.textRight(totals, x + w - 5, y + 15, Theme.MUTED);
        if (ui.hover(x, y, w, 27)) ui.tip(label, "You give\t" + Fmt.moneyExact(give), "You get\t" + Fmt.moneyExact(get));
    }
}
