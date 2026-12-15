package com.merkie.bageltv.view;

import com.merkie.bageltv.BagelTV;
import com.merkie.bageltv.Fmt;
import com.merkie.bageltv.chart.Candles;
import com.merkie.bageltv.chart.Chart;
import com.merkie.bageltv.chart.Histogram;
import com.merkie.bageltv.chart.Line;
import com.merkie.bageltv.chart.Spark;
import com.merkie.bageltv.chart.Stack;
import com.merkie.bageltv.chart.ValueFormat;
import com.merkie.bageltv.data.Api;
import com.merkie.bageltv.data.Models;
import com.merkie.bageltv.ui.Icon;
import com.merkie.bageltv.ui.Theme;
import com.merkie.bageltv.ui.Ui;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

/**
 * A chart with its own data: the market index, the top items, the top players' balances, or one of the economy's
 * series. The dashboard puts any of them in either of its chart slots, and the Economy view uses three.
 */
public abstract class Board {
    public static final String[] KINDS = {"index", "activity", "etf", "leaders", "players", "supply", "online", "escrow"};
    public static final String[] NAMES = {"Market index", "Money traded", "ETFs", "Top items", "Top players",
            "Money supply", "Players online", "Money in buy orders"};

    public final Chart chart;
    /** Drawn first in the chart's header: the dashboard's chart picker. Null where the chart is fixed. */
    public Chart.Controls picker;
    public int pickerWidth;
    /** An item or player a click on a line or bottom asset card asked for, opened on the next frame. */
    protected String openItem, openPlayer;

    protected Board(String key) {
        chart = new Chart(key);
        chart.emptyText = "No history in this range yet";
        chart.controls = (ui, x, y, right) -> {
            if (picker != null) x = picker.draw(ui, x, y, right);
            return controls(ui, x, y, right);
        };
    }

    public static Board create(String kind) {
        return switch (kind) {
            case "activity" -> new Activity();
            case "etf" -> new Etf();
            case "leaders" -> new Leaders();
            case "players" -> new Players();
            case "supply", "online", "escrow" -> new Economy(kind);
            default -> new Index();
        };
    }

    public static String name(String kind) {
        return NAMES[Parts.index(KINDS, kind)];
    }

    /** High-contrast palette color for a series in a multi-line board so dark items stay distinct. */
    protected static int seriesColor(int index) {
        return Theme.PALETTE[Math.floorMod(index, Theme.PALETTE.length)];
    }

    /** The board's own header controls after the picker. Returns the x after them. */
    protected int controls(Ui ui, int x, int y, int right) {
        return x;
    }

    /** Text in the header after a picker, such as the candle size, when it fits. */
    protected static int note(Ui ui, String text, int x, int y, int right) {
        if (x + ui.width(text) + 6 > right) return x;
        return x + 4 + ui.text(text, x + 4, y + 3, Theme.MUTED) + 4;
    }

    /** Window selector inside a maximized board's header (the page-level selector is covered while maximized). */
    protected int windowControl(Ui ui, int x, int y, int right) {
        if (!chart.maximized()) return x;
        int ww = ui.segmentsWidth(Parts.WINDOWS);
        if (x + ww + 8 > right) return x;
        ui.vline(x + 2, y, 13, Theme.BORDER);
        ui.segments(x + 3, y, Parts.WINDOWS, Parts.index(Parts.WINDOWS, Parts.window()), picked -> {
            BagelTV.config().window = Parts.WINDOWS[picked];
            BagelTV.config().save();
        }, false);
        ui.vline(x + 3 + ww, y, 13, Theme.BORDER);
        return x + 4 + ww;
    }

    /** Fetches what it needs and draws the chart, and its legend if it has one, in the box. */
    public void render(Ui ui, int x, int y, int w, int h) {
        if (openItem != null) {
            String item = openItem;
            openItem = null;
            ui.nav.item(item);
            return;
        }
        if (openPlayer != null) {
            String player = openPlayer;
            openPlayer = null;
            ui.nav.player(player);
            return;
        }
        chart.controlsWidth = pickerWidth;
        draw(ui, x, y, w, h);
    }

    protected abstract void draw(Ui ui, int x, int y, int w, int h);

    /** The loading or error state over a chart that has no data yet. */
    protected static void state(Ui ui, Api.Query<?> query, int x, int y, int w, int h) {
        if (query.data != null) return;
        if (query.error != null) ui.error(x, y + Chart.HEADER, w, h - Chart.HEADER, query.error, query::retry);
        else ui.spinner(x + w / 2 - 3, y + h / 2);
    }

    /** Compact item list card for maximized bottom sections. */
    protected void miniList(Ui ui, int x, int y, int w, int h, String title, List<Models.ItemRow> rows, String empty,
                            Function<Models.ItemRow, String> value, Function<Models.ItemRow, Integer> color) {
        int top = Parts.card(ui, x, y, w, h, title);
        if (rows == null || rows.isEmpty()) {
            ui.textCenter(ui.fit(empty, w - 8), x + w / 2, top + Math.max(4, (y + h - top) / 2 - 4), Theme.FAINT);
            return;
        }
        int count = Math.min(rows.size(), (y + h - 1 - top) / Theme.ROW);
        boolean spark = w >= 165;
        for (int i = 0; i < count; i++) {
            Models.ItemRow row = rows.get(i);
            int ry = top + i * Theme.ROW;
            boolean over = ui.click(x + 1, ry, w - 2, Theme.ROW, () -> openItem = row.item);
            if (over) {
                ui.fill(x + 1, ry, w - 2, Theme.ROW, Theme.HOVER);
                ui.tip(Parts.itemTip(row));
            }
            String text = value.apply(row);
            int valueW = Math.max(38, ui.width(text) + 4);
            int nameRoom = w - 6 - valueW - (spark ? 34 : 0);
            Parts.item(ui, row.item, row.label(), x + 2, ry, nameRoom);
            if (spark) Spark.draw(ui, x + w - 5 - valueW - 30, ry + 5, 28, 8, row.spark);
            ui.textRight(text, x + w - 5, ry + 6, color.apply(row));
        }
    }

    /** Compact buy-order opportunities card for maximized bottom sections. */
    protected void miniOrders(Ui ui, int x, int y, int w, int h, List<Models.OrderRow> rows) {
        int top = Parts.card(ui, x, y, w, h, "Best buy orders");
        if (rows == null || rows.isEmpty()) {
            ui.textCenter("No open buy orders", x + w / 2, top + Math.max(4, (y + h - top) / 2 - 4), Theme.FAINT);
            return;
        }
        int count = Math.min(rows.size(), (y + h - 1 - top) / Theme.ROW);
        for (int i = 0; i < count; i++) {
            Models.OrderRow row = rows.get(i);
            int ry = top + i * Theme.ROW;
            boolean over = ui.click(x + 1, ry, w - 2, Theme.ROW, () -> openItem = row.target());
            if (over) {
                ui.fill(x + 1, ry, w - 2, Theme.ROW, Theme.HOVER);
                ui.tip(OrdersView.tip(row));
            }
            String pool = Fmt.money(row.pool);
            String each = Fmt.money(row.price);
            int valueW = Math.max(38, ui.width(pool) + 4);
            boolean showEach = w >= 180;
            Parts.item(ui, row.target(), row.label(), x + 2, ry, w - 6 - valueW - (showEach ? ui.width(each) + 8 : 0));
            if (showEach) ui.textRight(each, x + w - 5 - valueW - 4, ry + 6, Theme.MUTED);
            ui.textRight(pool, x + w - 5, ry + 6, Theme.UP);
        }
    }

    private static List<Models.ItemRow> wholeItems(List<Models.ItemRow> rows) {
        if (rows == null) return List.of();
        return rows.stream().filter(row -> !row.variant()).toList();
    }

    private static List<Models.ItemRow> enoughTrades(List<Models.ItemRow> rows) {
        if (rows == null) return List.of();
        return rows.stream().filter(row -> row.trades != null && row.trades >= 5).toList();
    }

    /** The market index as candles over a turnover histogram. */
    static final class Index extends Board {
        private Object built;
        private String tf = "";
        private String lastWindow = "";

        Index() {
            super("market:index");
            chart.format = ValueFormat.INDEX;
            chart.histogramFormat = ValueFormat.MONEY;
            chart.canLog = false;
            chart.maximizedFooter = new Chart.Footer() {
                @Override
                public int height(int w, int h) {
                    return h < 260 ? 0 : Math.clamp(h * 26 / 100, 96, 154);
                }

                @Override
                public void draw(Ui ui, int x, int y, int w, int h) {
                    Api.Query<Models.Overview> overview = Api.get("/v1/market/overview?window=" + Parts.window(),
                            Models.Overview.class);
                    if (overview.data == null || overview.data.lists == null) {
                        ui.box(x, y, w, h, Theme.BG, Theme.BORDER);
                        if (overview.error == null) ui.spinner(x + w / 2 - 3, y + h / 2 - 3);
                        return;
                    }
                    Models.Lists lists = overview.data.lists;
                    int cols = w >= 520 ? 3 : 2;
                    for (int i = 0; i < cols; i++) {
                        int cx = x + i * (w + Parts.GAP) / cols;
                        int cw = x + (i + 1) * (w + Parts.GAP) / cols - Parts.GAP - cx;
                        switch (i) {
                            case 0 -> miniList(ui, cx, y, cw, h, "Top AH: $ traded (" + Parts.window() + ")",
                                    wholeItems(lists.turnover), "No trades yet",
                                    row -> Fmt.money(row.turnover), row -> Theme.TEXT);
                            case 1 -> miniList(ui, cx, y, cw, h, "Biggest gainers (" + Parts.window() + ")",
                                    enoughTrades(lists.gainers), "Not enough sales yet",
                                    row -> Fmt.pct(row.change), row -> Theme.change(row.change));
                            default -> miniList(ui, cx, y, cw, h, "Biggest losers (" + Parts.window() + ")",
                                    enoughTrades(lists.losers), "Not enough sales yet",
                                    row -> Fmt.pct(row.change), row -> Theme.change(row.change));
                        }
                    }
                }
            };
        }

        @Override
        protected int controls(Ui ui, int x, int y, int right) {
            x = windowControl(ui, x, y, right);
            return note(ui, tf + " candles", x, y, right);
        }

        @Override
        protected void draw(Ui ui, int x, int y, int w, int h) {
            String window = Parts.window();
            String next = MarketView.indexTf(window);
            Api.Query<Models.Candles> query = Api.get("/v1/market/candles?tf=" + next + "&limit=500",
                    Models.Candles.class);
            chart.loading = query.loading && query.data == null;
            if (query.data != null && (query.data != built || !window.equals(lastWindow))) {
                built = query.data;
                List<Models.Candle> list = query.data.candles == null ? List.of() : query.data.candles;
                int n = list.size();
                double[] t = new double[n], o = new double[n], hi = new double[n], lo = new double[n],
                        c = new double[n], v = new double[n];
                boolean[] up = new boolean[n];
                for (int i = 0; i < n; i++) {
                    Models.Candle candle = list.get(i);
                    t[i] = candle.t;
                    o[i] = candle.o;
                    hi[i] = candle.h;
                    lo[i] = candle.l;
                    c[i] = candle.c;
                    v[i] = candle.turnover == null ? 0 : candle.turnover;
                    up[i] = candle.c >= candle.o;
                }
                chart.candles = new Candles(t, o, hi, lo, c, MarketView.seconds(next));
                chart.histogram = new Histogram("Turnover", t, v, up, MarketView.seconds(next));
                if (!next.equals(tf) || !window.equals(lastWindow)) chart.fit();
            }
            tf = next;
            lastWindow = window;
            chart.title = picker == null ? "Market index, " + tf + " candles" : "";
            chart.render(ui, x, y, w, h);
            state(ui, query, x, y, w, h);
        }
    }

    /** Money moving through the economy per bucket: AH sales, orders paid, and their total, over AH trades. */
    public static final class Activity extends Board {
        private Object built;
        private String tf = "";
        private String lastWindow = "";

        public Activity() {
            super("market:activity");
            chart.format = ValueFormat.MONEY;
            chart.histogramFormat = ValueFormat.COUNT;
            chart.tagLines = true;
            chart.maximizedFooter = new Chart.Footer() {
                @Override
                public int height(int w, int h) {
                    return h < 260 ? 0 : Math.clamp(h * 26 / 100, 96, 154);
                }

                @Override
                public void draw(Ui ui, int x, int y, int w, int h) {
                    Api.Query<Models.Overview> overview = Api.get("/v1/market/overview?window=" + Parts.window(),
                            Models.Overview.class);
                    if (overview.data == null || overview.data.lists == null) {
                        ui.box(x, y, w, h, Theme.BG, Theme.BORDER);
                        if (overview.error == null) ui.spinner(x + w / 2 - 3, y + h / 2 - 3);
                        return;
                    }
                    Models.Lists lists = overview.data.lists;
                    int cols = w >= 520 ? 3 : 2;
                    for (int i = 0; i < cols; i++) {
                        int cx = x + i * (w + Parts.GAP) / cols;
                        int cw = x + (i + 1) * (w + Parts.GAP) / cols - Parts.GAP - cx;
                        switch (i) {
                            case 0 -> miniList(ui, cx, y, cw, h, "Top AH: $ traded (" + Parts.window() + ")",
                                    wholeItems(lists.turnover), "No trades yet",
                                    row -> Fmt.money(row.turnover), row -> Theme.TEXT);
                            case 1 -> miniList(ui, cx, y, cw, h, "Most ordered",
                                    lists.wanted, "No open buy orders",
                                    row -> Fmt.money(row.bidValue), row -> Theme.TEXT);
                            default -> miniOrders(ui, cx, y, cw, h, overview.data.opportunities);
                        }
                    }
                }
            };
        }

        private static String per(String tf) {
            return switch (tf) {
                case "1d" -> "per day";
                case "4h" -> "per 4h";
                case "1h" -> "per hour";
                case "15m" -> "per 15m";
                default -> "per 5m";
            };
        }

        @Override
        protected int controls(Ui ui, int x, int y, int right) {
            x = windowControl(ui, x, y, right);
            return note(ui, per(tf), x, y, right);
        }

        @Override
        protected void draw(Ui ui, int x, int y, int w, int h) {
            String window = Parts.window();
            String next = MarketView.leadersTf(window);
            Api.Query<Models.Candles> query = Api.get("/v1/market/candles?tf=" + next + "&limit=500",
                    Models.Candles.class);
            chart.loading = query.loading && query.data == null;
            if (query.data != null && (query.data != built || !window.equals(lastWindow))) {
                built = query.data;
                List<Models.Candle> list = query.data.candles == null ? List.of() : query.data.candles;
                int n = list.size();
                double[] t = new double[n], ah = new double[n], ord = new double[n], total = new double[n],
                        trades = new double[n];
                boolean[] up = new boolean[n];
                for (int i = 0; i < n; i++) {
                    Models.Candle candle = list.get(i);
                    t[i] = candle.t;
                    ah[i] = candle.turnover == null ? 0 : candle.turnover;
                    ord[i] = candle.orderTurnover == null ? 0 : candle.orderTurnover;
                    total[i] = ah[i] + ord[i];
                    trades[i] = candle.trades == null ? 0 : candle.trades;
                    up[i] = i == 0 || total[i] >= total[i - 1];
                }
                double bucket = MarketView.seconds(next);
                chart.lines.clear();
                chart.lineBucket = bucket;
                Line sum = new Line("Total", Theme.UP, t, total);
                sum.area = true;
                sum.thick = true;
                chart.lines.add(sum);
                chart.lines.add(new Line("AH sales", Theme.ACCENT, t, ah));
                chart.lines.add(new Line("Orders paid", Theme.ORDERS, t, ord));
                chart.histogram = new Histogram("AH sales", t, trades, up, bucket);
                if (!next.equals(tf) || !window.equals(lastWindow)) chart.fit();
            }
            tf = next;
            lastWindow = window;
            chart.title = picker == null ? "Money traded, " + per(tf) : "";
            chart.render(ui, x, y, w, h);
            state(ui, query, x, y, w, h);
        }
    }

    /** Curated BagelSMP baskets ("ETFs"): combined equal-weighted index or per-item % change comparison. */
    static final class Etf extends Board {
        private static final String[] IDS = {"whale", "amethyst", "farms", "building"};
        private static final String[] LABELS = {"Whale ETF", "Amethyst ETF", "Farm ETF", "Building ETF"};
        private static final String[] MODES = {"index", "compare"};
        private static final String[] MODE_LABELS = {"Index", "Compare (%)"};
        private final Object etfMenu = new Object(), modeMenu = new Object();
        private final Set<String> hidden = new HashSet<>();
        private Object built;
        private String shape = "";
        private Models.Etf data;

        Etf() {
            super("market:etf");
            chart.canLog = false;
            chart.onLineClick = line -> {
                if (line.icon != null) openItem = line.icon;
            };
            chart.maximizedFooter = new Chart.Footer() {
                @Override
                public int height(int w, int h) {
                    if (data == null || data.items == null || data.items.isEmpty() || h < 240) return 0;
                    int rows = assetRows(data.items.size(), w);
                    return Math.clamp(14 + rows * 44 + 8, 96, Math.min(168, h * 34 / 100));
                }

                @Override
                public void draw(Ui ui, int x, int y, int w, int h) {
                    if (data == null || data.items == null || data.items.isEmpty()) return;
                    boolean compare = "compare".equals(BagelTV.config().etfMode);
                    assetsPanel(ui, x, y, w, h, compare);
                }
            };
        }

        private static int assetCols(int count, int w) {
            if (count <= 4) return Math.min(count, w >= 520 ? 4 : 2);
            if (count <= 6) return w >= 600 ? 3 : 2;
            return w >= 680 ? 4 : w >= 480 ? 3 : 2;
        }

        private static int assetRows(int count, int w) {
            int cols = assetCols(count, w);
            return (count + cols - 1) / cols;
        }

        @Override
        protected int controls(Ui ui, int x, int y, int right) {
            var config = BagelTV.config();
            if (x + 65 > right) return x;
            x += ui.dropdown(etfMenu, x, y, LABELS, Parts.index(IDS, config.etf), picked -> {
                if (!IDS[picked].equals(config.etf)) hidden.clear();
                config.etf = IDS[picked];
                config.save();
            });
            if (x + 55 > right) return x;
            x += ui.dropdown(modeMenu, x, y, MODE_LABELS, Parts.index(MODES, config.etfMode), picked -> {
                config.etfMode = MODES[picked];
                config.save();
            });
            x = windowControl(ui, x, y, right);
            if (data != null && data.change != null) {
                String pct = Fmt.pct(data.change);
                if (x + ui.width(pct) + 8 <= right) {
                    x += 4 + ui.text(pct, x + 4, y + 3, Theme.change(data.change)) + 4;
                }
            }
            return x;
        }

        @Override
        protected void draw(Ui ui, int x, int y, int w, int h) {
            var config = BagelTV.config();
            String id = IDS[Parts.index(IDS, config.etf)];
            String mode = MODES[Parts.index(MODES, config.etfMode)];
            String window = Parts.window();
            Api.Query<Models.Etf> query = Api.get("/v1/market/etfs?id=" + id + "&window=" + window, Models.Etf.class);
            chart.loading = query.loading && query.data == null;
            String next = id + ":" + window + ":" + mode + ":" + hidden;
            if (query.data != null && (query.data != built || !next.equals(shape))) {
                boolean fresh = data == null || !id.equals(data.id) || !window.equals(data.window)
                        || !next.equals(shape);
                built = query.data;
                shape = next;
                data = query.data;
                build(query.data, mode);
                if (fresh) chart.fit();
            }
            chart.title = picker == null ? LABELS[Parts.index(IDS, id)] : "";
            int itemCount = data == null || data.items == null ? 0 : data.items.size();
            int rows = itemCount <= 4 && w >= 420 ? 1 : 2;
            int legendH = chart.maximized() || itemCount == 0 ? 0 : rows * 11 + 3;
            chart.render(ui, x, y, w, h - legendH);
            state(ui, query, x, y, w, h - legendH);
            if (legendH > 0) legend(ui, x, y + h - legendH + 2, w, rows, mode.equals("compare"));
        }

        private void build(Models.Etf etf, String mode) {
            chart.lines.clear();
            chart.refs.clear();
            chart.stack = null;
            chart.histogram = null;
            int n = etf.buckets == null ? 0 : etf.buckets.length;
            double[] t = new double[n];
            for (int i = 0; i < n; i++) t[i] = etf.buckets[i];
            chart.lineBucket = etf.tf == null ? 0 : MarketView.seconds(etf.tf);
            if (mode.equals("compare")) {
                chart.format = ValueFormat.CHANGE;
                chart.legendLines = false;
                chart.tagLines = false;
                chart.refs.add(new Chart.Ref("Start", 0, Theme.FAINT));
                List<Models.EtfItem> items = etf.items == null ? List.of() : etf.items;
                for (int idx = 0; idx < items.size(); idx++) {
                    Models.EtfItem one = items.get(idx);
                    double[] v = new double[n];
                    for (int i = 0; i < n; i++) {
                        v[i] = one.pct != null && i < one.pct.length && one.pct[i] != null ? one.pct[i] : Double.NaN;
                    }
                    Line line = new Line(Models.compact(one.name), seriesColor(idx), t, v);
                    line.icon = one.item;
                    line.markers = false;
                    line.visible = !hidden.contains(one.item);
                    chart.lines.add(line);
                }
            } else {
                chart.format = ValueFormat.INDEX;
                chart.legendLines = true;
                chart.tagLines = true;
                double base = etf.base > 0 ? etf.base : 1000;
                chart.refs.add(new Chart.Ref("Start", base, Theme.FAINT));
                double[] v = new double[n];
                for (int i = 0; i < n; i++) {
                    v[i] = etf.index != null && i < etf.index.length && etf.index[i] != null ? etf.index[i] : Double.NaN;
                }
                int color = etf.change == null ? Theme.ACCENT : Theme.change(etf.change);
                Line line = new Line(etf.name != null ? etf.name : "ETF", color, t, v);
                line.area = true;
                line.thick = true;
                line.markers = false;
                chart.lines.add(line);
            }
        }

        private void legend(Ui ui, int x, int y, int w, int rows, boolean compare) {
            List<Models.EtfItem> items = data.items == null ? List.of() : data.items;
            if (items.isEmpty()) return;
            int perRow = (items.size() + rows - 1) / rows;
            int cell = w / perRow;
            chart.highlight = -1;
            for (int i = 0; i < items.size(); i++) {
                Models.EtfItem one = items.get(i);
                int cx = x + i % perRow * cell, cy = y + i / perRow * 11;
                boolean off = compare && hidden.contains(one.item);
                boolean over = ui.click(cx, cy, cell - 1, 11, () -> {
                    if (compare) {
                        if (!hidden.remove(one.item)) hidden.add(one.item);
                    } else {
                        openItem = one.item;
                    }
                });
                if (over) {
                    ui.fill(cx, cy, cell - 1, 11, Theme.HOVER);
                    if (compare && !off) chart.highlight = i;
                    ui.tip(one.name, "Price\t" + Fmt.moneyExact(one.price),
                            one.change == null ? null : "Change (" + data.window + ")\t" + Fmt.pct(one.change));
                }
                int tx = cx + 2;
                if (compare) {
                    ui.fill(tx, cy + 1, 2, 8, off ? Theme.BORDER : seriesColor(i));
                    tx += 4;
                }
                ui.item(one.item, tx, cy + 1, 0.5F);
                tx += 11;
                String pct = one.change == null ? "" : Fmt.pct(one.change);
                int pctW = pct.isEmpty() ? 0 : ui.width(pct) + 4;
                boolean lit = !off && (!compare || chart.hoveredLine < 0 || chart.hoveredLine == i);
                ui.text(ui.fit(Models.compact(one.name), Math.max(10, cx + cell - 3 - pctW - tx)), tx, cy + 1,
                        off ? Theme.FAINT : lit ? Theme.TEXT : Theme.MUTED);
                if (!pct.isEmpty()) {
                    ui.textRight(pct, cx + cell - 3, cy + 1, off ? Theme.FAINT : Theme.change(one.change));
                }
            }
        }

        /** Dedicated bottom asset grid shown while the ETF chart is maximized. */
        private void assetsPanel(Ui ui, int x, int y, int w, int h, boolean compare) {
            List<Models.EtfItem> items = data.items;
            String title = (data.name != null ? data.name : "ETF") + " assets (" + data.window + ")";
            int top = Parts.card(ui, x, y, w, h, title);
            if (compare && !hidden.isEmpty()) {
                String label = "Show all";
                int bw = ui.width(label) + 10;
                boolean over = ui.click(x + w - bw - 2, y + 1, bw, 12, hidden::clear);
                if (over) ui.fill(x + w - bw - 2, y + 1, bw, 12, Theme.HOVER);
                ui.text(label, x + w - bw + 3, y + 3, over ? Theme.TEXT : Theme.ACCENT);
            } else {
                ui.textRight(items.size() + " items", x + w - 5, y + 3, Theme.FAINT);
            }
            int cols = assetCols(items.size(), w);
            int rows = (items.size() + cols - 1) / cols;
            int pad = 4, gap = 4;
            int innerX = x + pad, innerY = top + pad, innerW = w - pad * 2, innerH = y + h - 1 - pad - innerY;
            int cellH = Math.max(24, (innerH - (rows - 1) * gap) / rows);
            chart.highlight = -1;
            for (int i = 0; i < items.size(); i++) {
                Models.EtfItem one = items.get(i);
                int col = i % cols, row = i / cols;
                int cx = innerX + col * (innerW + gap) / cols;
                int cw = innerX + (col + 1) * (innerW + gap) / cols - gap - cx;
                int cy = innerY + row * (cellH + gap);
                if (cy + cellH > y + h - 1) break;
                boolean off = compare && hidden.contains(one.item);
                int accent = compare ? (off ? Theme.BORDER : seriesColor(i)) : Theme.change(one.change);
                boolean linked = compare && chart.hoveredLine == i;
                int openBtnW = compare ? 14 : 0;
                boolean over = ui.click(cx, cy, cw - openBtnW, cellH, () -> {
                    if (compare) {
                        if (!hidden.remove(one.item)) hidden.add(one.item);
                    } else {
                        openItem = one.item;
                    }
                });
                int fill = off ? Theme.BG : over ? Theme.HOVER : linked ? Theme.SELECTED : Theme.RAISED;
                int border = over || linked ? Theme.BORDER_STRONG : Theme.BORDER;
                ui.box(cx, cy, cw, cellH, fill, border);
                ui.fill(cx + 1, cy + 1, 3, cellH - 2, accent);
                if (compare) {
                    ui.iconButton(Icon.FORWARD, cx + cw - 14, cy + 1, 13, 13, false, true, "Open " + one.name,
                            () -> openItem = one.item);
                }
                if (over) {
                    if (compare && !off) chart.highlight = i;
                    ui.tip(one.name, "Price\t" + Fmt.moneyExact(one.price),
                            one.change == null ? null : "Change (" + data.window + ")\t" + Fmt.pct(one.change));
                }
                boolean bigIcon = cellH >= 28;
                int ix = cx + 7;
                if (bigIcon) ui.item(one.item, ix, cy + (cellH - 16) / 2);
                else ui.item(one.item, ix, cy + (cellH - 8) / 2, 0.5F);
                int tx = ix + (bigIcon ? 20 : 12);
                int right = cx + cw - 5 - openBtnW;
                String pct = one.change == null ? "" : Fmt.pct(one.change);
                int pctW = pct.isEmpty() ? 0 : ui.width(pct) + 6;
                int topRowY = cellH >= 32 ? cy + 5 : cy + 3;
                ui.text(ui.fit(Models.compact(one.name), Math.max(16, right - pctW - tx)), tx, topRowY,
                        off ? Theme.FAINT : Theme.TEXT);
                if (!pct.isEmpty()) {
                    ui.textRight(pct, right, topRowY, off ? Theme.FAINT : Theme.change(one.change));
                }
                if (cellH >= 28) {
                    int botRowY = cy + cellH - 12;
                    String price = Fmt.money(one.price);
                    int priceW = ui.text(price, tx, botRowY, off ? Theme.FAINT : Theme.MUTED);
                    int sparkMinX = tx + priceW + 8;
                    int sparkRight = cx + cw - 6;
                    int sparkW = Math.min(110, sparkRight - sparkMinX);
                    if (sparkW >= 20) {
                        Spark.draw(ui, sparkRight - sparkW, botRowY - 1, sparkW, 9, one.pct,
                                compare ? (off ? Theme.BORDER : seriesColor(i)) : 0);
                    }
                }
            }
        }
    }

    /** The ten leading items over the window, each a line in a distinct color; or their ranks; or shares. */
    static final class Leaders extends Board {
        private static final String[] METRICS = {"turnover", "volume", "trades"};
        private static final String[] METRIC_LABELS = {"by $ traded", "by items", "by sales"};
        private static final String[] MODES = {"value", "rank", "share"};
        private static final String[] MODE_LABELS = {"per bucket", "by rank", "as shares"};
        private final Object metricMenu = new Object(), modeMenu = new Object();
        private final Set<String> hidden = new HashSet<>();
        private Object built;
        private String shape = "";
        private Models.Leaders data;

        Leaders() {
            super("market:leaders");
            chart.legendLines = false;
            chart.tagLines = false;
            chart.onLineClick = line -> openItem = line.icon;
            chart.maximizedFooter = new Chart.Footer() {
                @Override
                public int height(int w, int h) {
                    if (data == null || thin || data.series == null || data.series.isEmpty() || h < 240) return 0;
                    int cols = leaderCols(data.series.size(), w);
                    int rows = (data.series.size() + cols - 1) / cols;
                    return Math.clamp(14 + rows * 40 + 8, 96, Math.min(168, h * 34 / 100));
                }

                @Override
                public void draw(Ui ui, int x, int y, int w, int h) {
                    if (data == null || thin || data.series == null || data.series.isEmpty()) return;
                    leadersPanel(ui, x, y, w, h);
                }
            };
        }

        private static int leaderCols(int count, int w) {
            if (count <= 4) return Math.min(count, 4);
            if (count <= 6) return w >= 600 ? 3 : 2;
            if (count <= 8) return w >= 680 ? 4 : 2;
            return w >= 780 ? 5 : w >= 560 ? 4 : 2;
        }

        @Override
        protected int controls(Ui ui, int x, int y, int right) {
            var config = BagelTV.config();
            if (x + 60 > right) return x;
            x += ui.dropdown(metricMenu, x, y, METRIC_LABELS, Parts.index(METRICS, config.leadersMetric), picked -> {
                config.leadersMetric = METRICS[picked];
                config.save();
            });
            if (x + 60 > right || thin) return windowControl(ui, x, y, right);
            x += ui.dropdown(modeMenu, x, y, MODE_LABELS, Parts.index(MODES, config.leadersMode), picked -> {
                config.leadersMode = MODES[picked];
                config.save();
            });
            return windowControl(ui, x, y, right);
        }

        @Override
        protected void draw(Ui ui, int x, int y, int w, int h) {
            var config = BagelTV.config();
            String window = Parts.window(), tf = MarketView.leadersTf(window);
            Api.Query<Models.Leaders> query = Api.get("/v1/market/leaders?metric=" + config.leadersMetric
                    + "&window=" + window + "&tf=" + tf + "&top=10", Models.Leaders.class);
            chart.loading = query.loading && query.data == null;
            String next = config.leadersMode + hidden;
            if (query.data != null && (query.data != built || !next.equals(shape))) {
                boolean fresh = data == null || !query.data.metric.equals(data.metric)
                        || !query.data.window.equals(data.window) || !next.equals(shape);
                built = query.data;
                shape = next;
                data = query.data;
                // Variants' totals are only a floor, so they do not rank against whole items.
                if (data.series != null) data.series.removeIf(one -> one.item != null && one.item.indexOf('[') >= 0);
                thin = busyBuckets(data) < 6;
                build(query.data, MarketView.seconds(tf));
                if (fresh) chart.fit();
            }
            chart.title = picker == null ? "Top items " + METRIC_LABELS[Parts.index(METRICS, config.leadersMetric)]
                    : "";
            // Lines over time need several buckets with trades; with fewer, the totals as bars say all there is.
            chart.body = thin && data != null ? this::bars : null;
            int rows = w >= 540 && data != null && data.series != null && data.series.size() <= 5 ? 1 : 2;
            int legendH = chart.maximized() || data == null || thin ? 0 : rows * 11 + 3;
            chart.render(ui, x, y, w, h - legendH);
            state(ui, query, x, y, w, h - legendH);
            if (legendH > 0) legend(ui, x, y + h - legendH + 2, w, rows);
        }

        private boolean thin;

        /** How many buckets of the window have any trades at all. */
        private static int busyBuckets(Models.Leaders leaders) {
            int n = leaders.buckets == null ? 0 : leaders.buckets.length, busy = 0;
            for (int i = 0; i < n; i++) {
                boolean any = leaders.other != null && i < leaders.other.length && leaders.other[i] > 0;
                if (leaders.series != null) {
                    for (Models.LeaderSeries one : leaders.series) any |= one.values != null && one.values[i] > 0;
                }
                if (any) busy++;
            }
            return busy;
        }

        public boolean thin() {
            return thin;
        }

        /** The window's totals as a ranked row of bars, in place of lines there is too little history for. */
        private void bars(Ui ui, int x, int y, int w, int h) {
            List<Models.LeaderSeries> series = data.series == null ? List.of() : data.series;
            if (series.isEmpty()) {
                ui.textCenter("No trades in this window yet", x + w / 2, y + h / 2 - 4, Theme.FAINT);
                return;
            }
            double most = 1;
            for (Models.LeaderSeries one : series) most = Math.max(most, one.total);
            boolean money = "turnover".equals(data.metric);
            int rowH = Math.clamp((h - 4) / series.size(), 11, Theme.ROW);
            int count = Math.min(series.size(), (h - 4) / rowH);
            int nameW = Math.clamp(w * 30 / 100, 60, 130), valueW = 50;
            for (int i = 0; i < count; i++) {
                Models.LeaderSeries one = series.get(i);
                int ry = y + 2 + i * rowH;
                boolean over = ui.click(x, ry, w, rowH, () -> openItem = one.item);
                if (over) {
                    ui.fill(x, ry, w, rowH, Theme.HOVER);
                    ui.tip(one.name, "Total\t" + (money ? Fmt.moneyExact(one.total) : Fmt.countExact(one.total)));
                }
                boolean icon = rowH >= 17;
                if (icon) ui.item(one.item, x + 2, ry + (rowH - 16) / 2);
                else ui.item(one.item, x + 3, ry + (rowH - 8) / 2, 0.5F);
                int tx = x + (icon ? 21 : 14);
                ui.text(ui.fit(Models.compact(one.name), nameW - (icon ? 21 : 14)), tx, ry + (rowH - 7) / 2,
                        Theme.TEXT);
                int barX = x + nameW + 4, barW = w - nameW - valueW - 10;
                int filled = Math.max(1, (int) Math.round(barW * one.total / most));
                ui.fill(barX, ry + rowH / 2 - 2, filled, 4, seriesColor(i));
                ui.textRight(money ? Fmt.money(one.total) : Fmt.count(one.total), x + w - 5, ry + (rowH - 7) / 2,
                        Theme.TEXT);
            }
        }

        private void build(Models.Leaders leaders, double bucket) {
            String mode = BagelTV.config().leadersMode;
            chart.lines.clear();
            chart.stack = null;
            chart.lineBucket = bucket;
            chart.invert = false;
            chart.fixedMin = chart.fixedMax = Double.NaN;
            chart.canLog = mode.equals("value");
            if (!chart.canLog) chart.log = false;
            int n = leaders.buckets == null ? 0 : leaders.buckets.length;
            double[] t = new double[n];
            for (int i = 0; i < n; i++) t[i] = leaders.buckets[i];
            List<Models.LeaderSeries> series = leaders.series == null ? List.of() : leaders.series;
            switch (mode) {
                case "share" -> {
                    int layers = series.size() + 1;
                    String[] names = new String[layers];
                    int[] colors = new int[layers];
                    double[][] values = new double[layers][];
                    for (int i = 0; i < series.size(); i++) {
                        names[i] = Models.compact(series.get(i).name);
                        colors[i] = seriesColor(i);
                        values[i] = series.get(i).values;
                    }
                    names[layers - 1] = "Everything else";
                    colors[layers - 1] = Theme.FAINT;
                    values[layers - 1] = leaders.other == null ? new double[n] : leaders.other;
                    Stack stack = new Stack(t, names, colors, values);
                    for (int i = 0; i < series.size(); i++) stack.shown[i] = !hidden.contains(series.get(i).item);
                    stack.rebuild();
                    chart.stack = stack;
                    chart.format = ValueFormat.SHARE;
                }
                case "rank" -> {
                    for (int idx = 0; idx < series.size(); idx++) {
                        Models.LeaderSeries one = series.get(idx);
                        double[] v = new double[n];
                        for (int i = 0; i < n; i++) {
                            v[i] = one.rank != null && one.rank[i] > 0 ? one.rank[i] : Double.NaN;
                        }
                        add(one, idx, t, v);
                    }
                    chart.invert = true;
                    chart.fixedMin = 0.4;
                    chart.fixedMax = Math.max(2, series.size()) + 0.6;
                    chart.format = ValueFormat.RANK;
                }
                default -> {
                    for (int idx = 0; idx < series.size(); idx++) add(series.get(idx), idx, t, series.get(idx).values);
                    chart.format = "turnover".equals(leaders.metric) ? ValueFormat.MONEY : ValueFormat.COUNT;
                }
            }
        }

        private void add(Models.LeaderSeries one, int idx, double[] t, double[] v) {
            Line line = new Line(Models.compact(one.name), seriesColor(idx), t, v);
            line.icon = one.item;
            line.markers = false;
            line.visible = !hidden.contains(one.item);
            chart.lines.add(line);
        }

        /** The series under the chart: hover one to pick it out, click to hide or show it. */
        private void legend(Ui ui, int x, int y, int w, int rows) {
            List<Models.LeaderSeries> series = data.series == null ? List.of() : data.series;
            if (series.isEmpty()) return;
            int perRow = (series.size() + rows - 1) / rows;
            int cell = w / perRow;
            chart.highlight = -1;
            boolean stacked = chart.stack != null;
            for (int i = 0; i < series.size(); i++) {
                Models.LeaderSeries one = series.get(i);
                int cx = x + i % perRow * cell, cy = y + i / perRow * 11;
                boolean off = hidden.contains(one.item);
                boolean over = ui.click(cx, cy, cell - 1, 11, () -> {
                    if (!hidden.remove(one.item)) hidden.add(one.item);
                });
                if (over) {
                    ui.fill(cx, cy, cell - 1, 11, Theme.HOVER);
                    if (!off && !stacked) chart.highlight = i;
                    ui.tip(one.name, "Total\t" + ("turnover".equals(data.metric) ? Fmt.moneyExact(one.total)
                            : Fmt.countExact(one.total)));
                }
                ui.fill(cx + 2, cy + 1, 2, 8, off ? Theme.BORDER : seriesColor(i));
                ui.item(one.item, cx + 6, cy + 1, 0.5F);
                boolean lit = !off && (chart.hoveredLine < 0 || chart.hoveredLine == i)
                        && (!stacked || chart.stack.hovered < 0 || chart.stack.hovered == i);
                ui.text(ui.fit(Models.compact(one.name), cell - 19), cx + 17, cy + 1, off ? Theme.FAINT
                        : lit ? Theme.TEXT : Theme.MUTED);
                if (i == 0) ui.mark("legend:first", cx + 20, cy + 5);
            }
        }

        /** Dedicated bottom grid of leading items while maximized. */
        private void leadersPanel(Ui ui, int x, int y, int w, int h) {
            List<Models.LeaderSeries> series = data.series;
            boolean money = "turnover".equals(data.metric);
            boolean stacked = chart.stack != null;
            int top = Parts.card(ui, x, y, w, h, "Top items "
                    + METRIC_LABELS[Parts.index(METRICS, BagelTV.config().leadersMetric)] + " (" + data.window + ")");
            if (!hidden.isEmpty()) {
                String label = "Show all";
                int bw = ui.width(label) + 10;
                boolean over = ui.click(x + w - bw - 2, y + 1, bw, 12, hidden::clear);
                if (over) ui.fill(x + w - bw - 2, y + 1, bw, 12, Theme.HOVER);
                ui.text(label, x + w - bw + 3, y + 3, over ? Theme.TEXT : Theme.ACCENT);
            }
            int cols = leaderCols(series.size(), w);
            int rows = (series.size() + cols - 1) / cols;
            int pad = 4, gap = 4;
            int innerX = x + pad, innerY = top + pad, innerW = w - pad * 2, innerH = y + h - 1 - pad - innerY;
            int cellH = Math.max(24, (innerH - (rows - 1) * gap) / rows);
            chart.highlight = -1;
            for (int i = 0; i < series.size(); i++) {
                Models.LeaderSeries one = series.get(i);
                int col = i % cols, row = i / cols;
                int cx = innerX + col * (innerW + gap) / cols;
                int cw = innerX + (col + 1) * (innerW + gap) / cols - gap - cx;
                int cy = innerY + row * (cellH + gap);
                if (cy + cellH > y + h - 1) break;
                boolean off = hidden.contains(one.item);
                int color = seriesColor(i);
                boolean linked = !stacked ? chart.hoveredLine == i : chart.stack.hovered == i;
                boolean over = ui.click(cx, cy, cw - 14, cellH, () -> {
                    if (!hidden.remove(one.item)) hidden.add(one.item);
                });
                ui.box(cx, cy, cw, cellH, off ? Theme.BG : over ? Theme.HOVER : linked ? Theme.SELECTED : Theme.RAISED,
                        over || linked ? Theme.BORDER_STRONG : Theme.BORDER);
                ui.fill(cx + 1, cy + 1, 3, cellH - 2, off ? Theme.BORDER : color);
                ui.iconButton(Icon.FORWARD, cx + cw - 14, cy + 1, 13, 13, false, true, "Open " + one.name,
                        () -> openItem = one.item);
                if (over) {
                    if (!off && !stacked) chart.highlight = i;
                    ui.tip(one.name, "Rank\t#" + (i + 1),
                            "Total\t" + (money ? Fmt.moneyExact(one.total) : Fmt.countExact(one.total)));
                }
                boolean bigIcon = cellH >= 28;
                int ix = cx + 7;
                if (bigIcon) ui.item(one.item, ix, cy + (cellH - 16) / 2);
                else ui.item(one.item, ix, cy + (cellH - 8) / 2, 0.5F);
                int tx = ix + (bigIcon ? 20 : 12);
                int right = cx + cw - 18;
                int topRowY = cellH >= 32 ? cy + 5 : cy + 3;
                ui.text(ui.fit(Models.compact(one.name), Math.max(14, right - tx)), tx, topRowY,
                        off ? Theme.FAINT : Theme.TEXT);
                if (cellH >= 28) {
                    int botRowY = cy + cellH - 12;
                    String total = money ? Fmt.money(one.total) : Fmt.count(one.total);
                    int tw = ui.text(total, tx, botRowY, off ? Theme.FAINT : Theme.MUTED);
                    int sparkMinX = tx + tw + 6;
                    int sparkRight = cx + cw - 6;
                    int sparkW = Math.min(96, sparkRight - sparkMinX);
                    if (sparkW >= 18) Spark.draw(ui, sparkRight - sparkW, botRowY - 1, sparkW, 9, one.values,
                            off ? Theme.BORDER : color);
                }
            }
        }
    }

    /** The richest players' balances against each other, a head at the end of each line. */
    static final class Players extends Board {
        private static final String[] WINDOWS = {"24h", "7d", "30d"};
        private Object built;
        private Models.PlayersHistory data;
        private final Set<String> hidden = new HashSet<>();
        private String shape = "";
        private String window = "30d";

        Players() {
            super("market:players");
            chart.legendLines = false;
            chart.tagLines = false;
            chart.onLineClick = line -> openPlayer = line.head;
            chart.maximizedFooter = new Chart.Footer() {
                @Override
                public int height(int w, int h) {
                    if (data == null || data.series == null || data.series.isEmpty() || h < 240) return 0;
                    int cols = w >= 640 ? 4 : 2;
                    int rows = (data.series.size() + cols - 1) / cols;
                    return Math.clamp(14 + rows * 42 + 8, 96, Math.min(168, h * 34 / 100));
                }

                @Override
                public void draw(Ui ui, int x, int y, int w, int h) {
                    if (data == null || data.series == null || data.series.isEmpty()) return;
                    playersPanel(ui, x, y, w, h);
                }
            };
        }

        @Override
        protected int controls(Ui ui, int x, int y, int right) {
            int ww = ui.segmentsWidth(WINDOWS);
            if (x + ww + 8 <= right) {
                ui.vline(x + 2, y, 13, Theme.BORDER);
                ui.segments(x + 3, y, WINDOWS, Parts.index(WINDOWS, window), picked -> window = WINDOWS[picked], false);
                ui.vline(x + 3 + ww, y, 13, Theme.BORDER);
                return x + 4 + ww;
            }
            return note(ui, "balances, " + window, x, y, right);
        }

        @Override
        protected void draw(Ui ui, int x, int y, int w, int h) {
            Api.Query<Models.PlayersHistory> query = Api.get("/v1/players/history?top=8&window=" + window,
                    Models.PlayersHistory.class);
            chart.loading = query.loading && query.data == null;
            String next = window + ":" + hidden;
            if (query.data != null && (query.data != built || !shape.equals(next))) {
                boolean fresh = built == null || !shape.startsWith(window + ":");
                built = query.data;
                data = query.data;
                shape = next;
                chart.lines.clear();
                List<Models.PlayerSeries> series = data.series == null ? List.of() : data.series;
                for (int s = 0; s < series.size(); s++) {
                    Models.PlayerSeries one = series.get(s);
                    List<Models.MoneyPoint> points = one.points == null ? List.of() : one.points;
                    List<Models.MoneyPoint> good = new ArrayList<>();
                    for (Models.MoneyPoint point : points) if (point.money != null) good.add(point);
                    double[] t = new double[good.size()], v = new double[good.size()];
                    for (int i = 0; i < t.length; i++) {
                        t[i] = good.get(i).t;
                        v[i] = good.get(i).money;
                    }
                    Line line = new Line(one.name, seriesColor(s), t, v);
                    line.head = one.name;
                    line.markers = false;
                    line.visible = !hidden.contains(one.name);
                    chart.lines.add(line);
                }
                if (fresh) chart.fit();
            }
            chart.title = picker == null ? "Top players' balances" : "";
            int rows = w >= 540 ? 1 : 2;
            int legendH = chart.maximized() || data == null ? 0 : rows * 11 + 3;
            chart.render(ui, x, y, w, h - legendH);
            state(ui, query, x, y, w, h - legendH);
            if (legendH == 0) return;
            List<Models.PlayerSeries> series = data.series == null ? List.of() : data.series;
            if (series.isEmpty()) return;
            int perRow = (series.size() + rows - 1) / rows, cell = w / perRow, ly = y + h - legendH + 2;
            chart.highlight = -1;
            for (int i = 0; i < series.size(); i++) {
                Models.PlayerSeries one = series.get(i);
                int cx = x + i % perRow * cell, cy = ly + i / perRow * 11;
                boolean off = hidden.contains(one.name);
                boolean over = ui.click(cx, cy, cell - 1, 11, () -> {
                    if (!hidden.remove(one.name)) hidden.add(one.name);
                });
                if (over) {
                    ui.fill(cx, cy, cell - 1, 11, Theme.HOVER);
                    if (!off) chart.highlight = i;
                    ui.tip(one.name, "Balance\t" + Fmt.moneyExact(one.balance));
                }
                ui.fill(cx + 2, cy + 1, 2, 8, off ? Theme.BORDER : seriesColor(i));
                ui.head(one.name, cx + 6, cy + 1, 8);
                boolean lit = !off && (chart.hoveredLine < 0 || chart.hoveredLine == i);
                ui.text(ui.fit(one.name, cell - 19), cx + 17, cy + 1, off ? Theme.FAINT : lit ? Theme.TEXT
                        : Theme.MUTED);
            }
        }

        /** Dedicated bottom player grid while maximized. */
        private void playersPanel(Ui ui, int x, int y, int w, int h) {
            List<Models.PlayerSeries> series = data.series;
            int top = Parts.card(ui, x, y, w, h, "Top players (" + window + ")");
            if (!hidden.isEmpty()) {
                String label = "Show all";
                int bw = ui.width(label) + 10;
                boolean over = ui.click(x + w - bw - 2, y + 1, bw, 12, hidden::clear);
                if (over) ui.fill(x + w - bw - 2, y + 1, bw, 12, Theme.HOVER);
                ui.text(label, x + w - bw + 3, y + 3, over ? Theme.TEXT : Theme.ACCENT);
            }
            int cols = w >= 640 ? 4 : 2;
            int rows = (series.size() + cols - 1) / cols;
            int pad = 4, gap = 4;
            int innerX = x + pad, innerY = top + pad, innerW = w - pad * 2, innerH = y + h - 1 - pad - innerY;
            int cellH = Math.max(24, (innerH - (rows - 1) * gap) / rows);
            chart.highlight = -1;
            for (int i = 0; i < series.size(); i++) {
                Models.PlayerSeries one = series.get(i);
                int col = i % cols, row = i / cols;
                int cx = innerX + col * (innerW + gap) / cols;
                int cw = innerX + (col + 1) * (innerW + gap) / cols - gap - cx;
                int cy = innerY + row * (cellH + gap);
                if (cy + cellH > y + h - 1) break;
                boolean off = hidden.contains(one.name);
                int color = seriesColor(i);
                boolean linked = chart.hoveredLine == i;
                boolean over = ui.click(cx, cy, cw - 14, cellH, () -> {
                    if (!hidden.remove(one.name)) hidden.add(one.name);
                });
                ui.box(cx, cy, cw, cellH, off ? Theme.BG : over ? Theme.HOVER : linked ? Theme.SELECTED : Theme.RAISED,
                        over || linked ? Theme.BORDER_STRONG : Theme.BORDER);
                ui.fill(cx + 1, cy + 1, 3, cellH - 2, off ? Theme.BORDER : color);
                ui.iconButton(Icon.FORWARD, cx + cw - 14, cy + 1, 13, 13, false, true, "Open " + one.name,
                        () -> openPlayer = one.name);
                Double[] pts = moneyPoints(one.points);
                Double change = seriesChange(pts);
                if (over) {
                    if (!off) chart.highlight = i;
                    ui.tip(one.name, "Balance\t" + Fmt.moneyExact(one.balance),
                            change == null ? null : "Change (" + window + ")\t" + Fmt.pct(change));
                }
                int headSize = cellH >= 28 ? 16 : 10;
                int hx = cx + 7;
                ui.head(one.name, hx, cy + (cellH - headSize) / 2, headSize);
                int tx = hx + headSize + 5;
                int right = cx + cw - 18;
                int topRowY = cellH >= 32 ? cy + 5 : cy + 3;
                String pct = change == null ? "" : Fmt.pct(change);
                int pctW = pct.isEmpty() ? 0 : ui.width(pct) + 6;
                ui.text(ui.fit(one.name, Math.max(14, right - pctW - tx)), tx, topRowY, off ? Theme.FAINT : Theme.TEXT);
                if (!pct.isEmpty()) ui.textRight(pct, right, topRowY, off ? Theme.FAINT : Theme.change(change));
                if (cellH >= 28) {
                    int botRowY = cy + cellH - 12;
                    String bal = Fmt.money(one.balance);
                    int bw = ui.text(bal, tx, botRowY, off ? Theme.FAINT : Theme.MUTED);
                    int sparkMinX = tx + bw + 6;
                    int sparkRight = cx + cw - 6;
                    int sparkW = Math.min(96, sparkRight - sparkMinX);
                    if (sparkW >= 18) Spark.draw(ui, sparkRight - sparkW, botRowY - 1, sparkW, 9, pts,
                            off ? Theme.BORDER : color);
                }
            }
        }

        private static Double[] moneyPoints(List<Models.MoneyPoint> points) {
            if (points == null || points.isEmpty()) return new Double[0];
            Double[] out = new Double[points.size()];
            for (int i = 0; i < points.size(); i++) out[i] = points.get(i).money;
            return out;
        }

        private static Double seriesChange(Double[] values) {
            Double first = null, last = null;
            for (Double v : values) {
                if (v == null) continue;
                if (first == null) first = v;
                last = v;
            }
            return first == null || last == null || first <= 0 ? null : last / first - 1;
        }
    }

    /** One of the economy's series: all the money there is, players online, or money locked in buy orders. */
    public static final class Economy extends Board {
        private final String kind;
        private Object built;
        private Models.EconomyHistory data;

        public Economy(String kind) {
            super("economy:" + kind);
            this.kind = kind;
            if (kind.equals("online")) chart.format = ValueFormat.COUNT;
            chart.maximizedFooter = new Chart.Footer() {
                @Override
                public int height(int w, int h) {
                    return h < 260 ? 0 : Math.clamp(h * 25 / 100, 96, 146);
                }

                @Override
                public void draw(Ui ui, int x, int y, int w, int h) {
                    economyPanel(ui, x, y, w, h);
                }
            };
        }

        @Override
        protected int controls(Ui ui, int x, int y, int right) {
            return windowControl(ui, x, y, right);
        }

        @Override
        protected void draw(Ui ui, int x, int y, int w, int h) {
            Api.Query<Models.EconomyHistory> query = Api.get("/v1/economy?window=" + Parts.window(),
                    Models.EconomyHistory.class);
            chart.loading = query.loading && query.data == null;
            if (query.data != null && query.data != built) {
                built = query.data;
                data = query.data;
                chart.lines.clear();
                Line line = switch (kind) {
                    case "online" -> sampled("Online", Theme.UP, query.data, sample -> sample.online, false);
                    case "escrow" -> sampled("Locked", Theme.WARN, query.data, sample -> sample.orderEscrow, true);
                    default -> supply(query.data);
                };
                line.thick = true;
                chart.lines.add(line);
            }
            chart.title = picker == null ? name(kind) : "";
            chart.render(ui, x, y, w, h);
            state(ui, query, x, y, w, h);
        }

        private void economyPanel(Ui ui, int x, int y, int w, int h) {
            int bodyY = y;
            if (data != null && data.now != null) {
                Models.Economy now = data.now;
                int count = w >= 520 ? 5 : 3;
                for (int i = 0; i < count; i++) {
                    int tx = x + i * (w + Parts.GAP) / count;
                    int tw = x + (i + 1) * (w + Parts.GAP) / count - Parts.GAP - tx;
                    switch (i) {
                        case 0 -> Parts.tile(ui, tx, y, tw, "Money supply", Fmt.money(now.totalMoney),
                                Fmt.pct(now.totalMoneyChange), Theme.change(now.totalMoneyChange),
                                "All the money players hold", "Total\t" + Fmt.moneyExact(now.totalMoney));
                        case 1 -> Parts.tile(ui, tx, y, tw, "Players online", Fmt.count(now.online), null, 0);
                        case 2 -> Parts.tile(ui, tx, y, tw, "In buy orders", Fmt.money(now.orderEscrow),
                                now.totalMoney == null || now.orderEscrow == null || now.totalMoney == 0 ? null
                                        : Fmt.share(now.orderEscrow / now.totalMoney), Theme.MUTED,
                                "Money locked in open buy orders", "Locked\t" + Fmt.moneyExact(now.orderEscrow));
                        case 3 -> Parts.tile(ui, tx, y, tw, "Open buy orders", Fmt.count(now.openOrders), null, 0);
                        default -> Parts.tile(ui, tx, y, tw, "Players, all time", Fmt.count(now.players), null, 0);
                    }
                }
                bodyY = y + 27 + Parts.GAP;
            }
            int bodyH = y + h - bodyY;
            if (bodyH < 34) return;
            if ("supply".equals(kind)) {
                topPlayersStrip(ui, x, bodyY, w, bodyH);
                return;
            }
            Api.Query<Models.Overview> overview = Api.get("/v1/market/overview?window=" + Parts.window(),
                    Models.Overview.class);
            if (overview.data == null || overview.data.lists == null) {
                ui.box(x, bodyY, w, bodyH, Theme.BG, Theme.BORDER);
                if (overview.error == null) ui.spinner(x + w / 2 - 3, bodyY + bodyH / 2 - 3);
                return;
            }
            Models.Lists lists = overview.data.lists;
            int half = (w - Parts.GAP) / 2;
            if ("escrow".equals(kind)) {
                miniList(ui, x, bodyY, half, bodyH, "Most ordered", lists.wanted, "No open buy orders",
                        row -> Fmt.money(row.bidValue), row -> Theme.TEXT);
                miniOrders(ui, x + half + Parts.GAP, bodyY, w - half - Parts.GAP, bodyH, overview.data.opportunities);
            } else {
                miniList(ui, x, bodyY, half, bodyH, "Top AH: $ traded (" + Parts.window() + ")",
                        wholeItems(lists.turnover), "No trades yet", row -> Fmt.money(row.turnover), row -> Theme.TEXT);
                miniList(ui, x + half + Parts.GAP, bodyY, w - half - Parts.GAP, bodyH,
                        "Top AH: items (" + Parts.window() + ")", wholeItems(lists.volume), "No trades yet",
                        row -> Fmt.count(row.volume), row -> Theme.TEXT);
            }
        }

        private void topPlayersStrip(Ui ui, int x, int y, int w, int h) {
            int top = Parts.card(ui, x, y, w, h, "Richest players");
            Api.Query<Models.Players> query = Api.get("/v1/players?sort=trueBalance&order=desc&limit=8&offset=0",
                    Models.Players.class);
            if (query.data == null || query.data.players == null) {
                if (query.error == null) ui.spinner(x + w / 2 - 3, top + (y + h - top) / 2 - 3);
                return;
            }
            List<Models.PlayerRow> players = query.data.players;
            int cols = w >= 600 ? 4 : 2;
            int rows = Math.max(1, Math.min(2, (y + h - 1 - top - 4) / 22));
            int pad = 4, gap = 4;
            int innerX = x + pad, innerY = top + pad, innerW = w - pad * 2, innerH = y + h - 1 - pad - innerY;
            int cellH = Math.max(18, (innerH - (rows - 1) * gap) / rows);
            int limit = Math.min(players.size(), cols * rows);
            for (int i = 0; i < limit; i++) {
                Models.PlayerRow row = players.get(i);
                int col = i % cols, r = i / cols;
                int cx = innerX + col * (innerW + gap) / cols;
                int cw = innerX + (col + 1) * (innerW + gap) / cols - gap - cx;
                int cy = innerY + r * (cellH + gap);
                boolean over = ui.click(cx, cy, cw, cellH, () -> openPlayer = row.name);
                ui.box(cx, cy, cw, cellH, over ? Theme.HOVER : Theme.RAISED,
                        over ? Theme.BORDER_STRONG : Theme.BORDER);
                if (over) {
                    ui.tip(row.name, "True balance\t" + (row.exact ? Fmt.moneyExact(row.trueBalance)
                                    : "~" + Fmt.money(row.trueBalance)),
                            "Balance\t" + (row.exact ? Fmt.moneyExact(row.balance) : "~" + Fmt.money(row.balance)),
                            "In orders\t" + Fmt.moneyExact(row.escrow));
                }
                int hs = cellH >= 24 ? 12 : 8;
                ui.head(row.name, cx + 5, cy + (cellH - hs) / 2, hs);
                String val = (row.exact ? "" : "~") + Fmt.money(row.trueBalance);
                int vw = ui.width(val) + 6;
                int tx = cx + 9 + hs;
                ui.text(ui.fit(row.name, Math.max(12, cx + cw - 5 - vw - tx)), tx, Ui.textY(cy, cellH), Theme.TEXT);
                ui.textRight(val, cx + cw - 5, Ui.textY(cy, cellH), Theme.ACCENT);
            }
        }

        /** Bagel's daily totals up to where our own samples start, then ours. */
        private static Line supply(Models.EconomyHistory data) {
            List<Models.Economy> series = data.series == null ? List.of() : data.series;
            List<Models.EconomyDay> daily = data.daily == null ? List.of() : data.daily;
            double firstSample = series.isEmpty() ? Double.POSITIVE_INFINITY : series.getFirst().t;
            List<double[]> points = new ArrayList<>();
            for (Models.EconomyDay day : daily) {
                if (day.totalMoney != null && day.t < firstSample) points.add(new double[] {day.t, day.totalMoney});
            }
            for (Models.Economy sample : series) {
                if (sample.totalMoney != null) points.add(new double[] {sample.t, sample.totalMoney});
            }
            Line line = line("Total", Theme.ACCENT, points);
            line.area = true;
            return line;
        }

        private static Line sampled(String name, int color, Models.EconomyHistory data,
                                    Function<Models.Economy, Double> value, boolean area) {
            List<double[]> points = new ArrayList<>();
            if (data.series != null) {
                for (Models.Economy sample : data.series) {
                    Double one = value.apply(sample);
                    if (one != null) points.add(new double[] {sample.t, one});
                }
            }
            Line line = line(name, color, points);
            line.area = area;
            return line;
        }

        private static Line line(String name, int color, List<double[]> points) {
            double[] t = new double[points.size()], v = new double[points.size()];
            for (int i = 0; i < t.length; i++) {
                t[i] = points.get(i)[0];
                v[i] = points.get(i)[1];
            }
            return new Line(name, color, t, v);
        }
    }
}
