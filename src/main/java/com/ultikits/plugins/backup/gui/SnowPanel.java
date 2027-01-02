package com.ultikits.plugins.backup.gui;

import com.ultikits.plugins.backup.entity.BackupMetadata;
import com.ultikits.ultitools.text.Text;
import com.ultikits.ultitools.ui.*;
import com.ultikits.ultitools.ui.layout.*;
import org.bukkit.Material;

import java.util.ArrayList;
import java.util.List;

import static com.ultikits.ultitools.ui.layout.FontSize.*;

/** Coordinates are panel pixels. Text baselines share the nine-pixel grid. */
final class SnowPanel<A> {
    static final int INK = 0x151929, CARD = 0x252c41, WHITE = 0xfff9ee, MUTED = 0xc0c9df,
        ICE = 0x9edaff, GOLD = 0xffdb87, RED = 0xffa39b,
        GREEN = 0x91edb4;
    private static final Node<?> LANDSCAPE = landscape();
    private static final Node<?> HOURGLASS = hourglass();
    private final int height;
    private int listTop = 32;
    final Canvas.Builder<A> canvas;
    final BuildScope scope;

    SnowPanel(BuildScope scope, int width, int height) {
        this.scope = scope;
        this.height = height;
        canvas = Canvas.builder(width, height);
    }

    static <A> Layout<A> page(Text title, Choice<A> plain, UiComponent<A> drawing) {
        return Layout.<A>builder(title).theme(Theme.DARK).noTitle()
            .style(LayoutPart.PLATE, (style, state) -> style.fill(INK).border(0x57647d))
            .style(LayoutPart.LEAVE, (style, state) -> style.fill(CARD).textColor(MUTED)
                .border(0x0d1120).borderWidth(1).radius(0).bold(false))
            .fallback(plain).root(drawing).build();
    }

    void rect(int x, int y, int w, int h, int color) {
        canvas.at(x, y, Shape.rectangle().width(w).height(h).fill(color).build());
    }

    void tile(int x, int y, int w, int h, int color) {
        canvas.at(x, y, Shape.rectangle().width(w).height(h).radius(1).fill(color).build());
    }

    static String clean(String value) {
        return value.replaceAll("(?i)[&§](?:#[0-9a-f]{6}|[0-9a-fk-orx])", "").replaceAll("\\R", " ");
    }

    Text fit(Text text, int width, FontSize size, boolean bold) {
        String value = clean(scope.plain(text));
        Text plain = Text.plain(value);
        if (scope.width(plain, size, bold) <= width) return plain;
        int end = 0;
        while (end < value.length()) {
            int next = value.offsetByCodePoints(end, 1);
            if (scope.width(Text.plain(value.substring(0, next) + "..."), size, bold) > width) break;
            end = next;
        }
        return Text.plain(value.substring(0, end) + "...");
    }

    List<Text> wrap(String value, int width, FontSize size) {
        var lines = new ArrayList<Text>();
        for (int start = 0; start < value.length();) {
            int end = start;
            while (end < value.length()) {
                int next = value.offsetByCodePoints(end, 1);
                if (scope.width(Text.plain(value.substring(start, next)), size, false) > width) break;
                end = next;
            }
            if (end == start) throw new IllegalArgumentException("Glyph exceeds panel width");
            lines.add(Text.plain(value.substring(start, end)));
            start = end;
        }
        return lines;
    }

    void result(Text status) {
        var lines = wrap(withoutMark(status), 256, SMALL);
        // Six lines leave four rows of two-line cards. Longer overrides need the plain dialog.
        if (lines.size() > 6) throw new IllegalArgumentException("Result exceeds the list panel");
        int h = Math.max(27, lines.size() * 9);
        listTop = h + 5;
        tile(0, 0, 288, h, 0x223b59);
        canvas.at(6, (h - 16) / 2, Node.icon(UiIcon.item(Material.EXPERIENCE_BOTTLE), 16));
        int y = (h - lines.size() * 9) / 2;
        for (Text line : lines) {
            label(26, y, line, SMALL, WHITE, false);
            y += 9;
        }
    }

    private String withoutMark(Text status) {
        return clean(scope.plain(status)).replaceAll("[✔✖⚠]", "").strip();
    }

    /** The outcome of a restore, with a drawn mark in place of the message's own. */
    static <A> Node<A> receipt(BuildScope scope, Text title, BackupMetadata row, Text reason, Text status, int color,
                               Text back, A action) {
        var measure = new SnowPanel<A>(scope, 288, 162);
        var lines = measure.wrap(measure.withoutMark(status), 248, BODY);
        // Longer overrides need the plain dialog.
        if (lines.size() > 6) throw new IllegalArgumentException("Result exceeds the receipt panel");
        int card = 11 + lines.size() * 10;
        var p = new SnowPanel<A>(scope, 288, Math.max(108, 57 + card + 31));
        p.header(title, Text.plain(row.getPlayerName()));
        p.summary(row, reason);
        p.tile(0, 57, 288, card, CARD);
        p.rect(0, 58, 2, card - 2, color);
        if (color == GREEN) {
            for (int i = 0; i < 3; i++) p.rect(9 + i, 64 + i, 2, 2, color);
            for (int i = 0; i < 5; i++) p.rect(12 + i, 65 - i, 2, 2, color);
        } else {
            p.rect(12, 61, 2, 5, color);
            p.rect(12, 68, 2, 2, color);
        }
        int y = 63;
        for (Text line : lines) {
            p.label(26, y, line, BODY, color, false);
            y += 10;
        }
        p.button(68, 152, back, Kind.PRIMARY, "back", action, back);
        return p.canvas.build();
    }

    void label(int x, int y, Text text, FontSize size, int color, boolean bold) {
        canvas.at(x, y, Node.<A>text(text).size(size).color(color).bold(bold));
    }

    void right(int edge, int y, Text text, FontSize size, int color, boolean bold) {
        label(edge - scope.width(text, size, bold), y, text, size, color, bold);
    }

    @SuppressWarnings("unchecked") // Immutable decoration has no actions.
    void header(Text title, Text info) {
        title = fit(title, 145, TITLE, true);
        info = fit(info, 150, SMALL, false);
        tile(0, 0, 288, 26, 0x223b59);
        FontSize size = scope.width(info, BODY, false) + scope.width(title, TITLE, true) > 250 ? SMALL : BODY;
        title = fit(title, 246 - scope.width(info, size, false), TITLE, true);
        int end = 281 - scope.width(info, size, false);
        if (end >= 185 && scope.width(title, TITLE, true) <= 80) {
            canvas.at(108, 0, (Node<A>) LANDSCAPE);
        }
        rect(1, 25, 286, 1, ICE);
        rect(1, 24, 38, 1, ICE);
        canvas.at(6, 5, Node.icon(UiIcon.item(Material.EXPERIENCE_BOTTLE), 16));
        label(27, 9, title, TITLE, WHITE, true);
        label(end, 9, info, size, ICE, false);
    }

    void summary(BackupMetadata row, Text reason) {
        tile(0, 29, 288, 24, CARD);
        tile(7, 32, 16, 16, 0x605264);
        canvas.at(11, 36, Node.icon(UiIcon.head(java.util.UUID.fromString(row.getPlayerUuid())), 8));
        label(28, 36, fit(reason, 105, BODY, true), BODY, "DEATH".equalsIgnoreCase(row.getBackupReason()) ? GOLD : WHITE, true);
        right(279, 36, Text.plain(row.getFormattedTime()), MEDIUM, WHITE, true);
    }

    void warning(Text warning, int y) {
        tile(0, y - 4, 288, 17, 0x4a2a38);
        rect(9, y + 1, 2, 4, RED);
        rect(9, y + 6, 2, 1, RED);
        FontSize size = scope.width(warning, BODY, false) > 260 ? SMALL : BODY;
        label(22, y, fit(warning, 260, size, false), size, RED, false);
    }

    @SuppressWarnings("unchecked")
    void empty(Text title, Text help) {
        int y = Math.max(42, listTop);
        canvas.at(34, y, (Node<A>) HOURGLASS);
        label(120, y + 3, fit(title, 162, MEDIUM, true), MEDIUM, WHITE, true);
        label(120, y + 21, fit(help, 162, BODY, false), BODY, MUTED, false);
    }

    private static Node<?> hourglass() {
        var p = new SnowPanel<Void>(null, 56, 30);
        String[] mask = {"bbbbbbbbbbbbb", "accccccccccca", ".bwwwwwwwwwb.", ".bwssssssswb.",
            "..bwssssswb..", "...bwssswb...", "....bwswb....", ".....bwb.....", "....bwswb....",
            "...bw.s.wb...", "..bw..s..wb..", ".bw..sss..wb.", ".bwssssssswb.", "accccccccccca", "bbbbbbbbbbbbb"};
        int[] colors = {GOLD, 0x6e543f, 0xefb663, 0xb9e0fa, 0xf5cd75};
        for (int y = 0; y < mask.length; y++) {
            String row = mask[y];
            for (int x = 0, end; x < row.length(); x = end) {
                end = x + 1;
                while (end < row.length() && row.charAt(end) == row.charAt(x)) end++;
                if (row.charAt(x) != '.') p.rect(18 + x*2, y*2, (end-x)*2, 2, colors["abcws".indexOf(row.charAt(x))]);
            }
        }
        p.rect(4, 8, 5, 1, ICE);
        p.rect(6, 6, 1, 5, ICE);
        p.rect(51, 21, 5, 1, ICE);
        p.rect(53, 19, 1, 5, ICE);
        p.rect(0, 20, 2, 2, GOLD);
        p.rect(48, 4, 2, 2, GOLD);
        return p.canvas.build();
    }

    enum Kind { PRIMARY, QUIET, WEAK, DANGER }

    void button(int x, int w, Text label, Kind kind, String key, A action, Text hint) {
        var b = new SnowPanel<A>(scope, w, 18);
        boolean primary = kind == Kind.PRIMARY;
        boolean danger = kind == Kind.DANGER;
        b.tile(0, 0, w, 18, 0x0d1120);
        b.tile(0, 0, w, 16, primary ? ICE : danger ? 0x60333f : kind == Kind.WEAK ? CARD : 0x38435c);
        b.rect(2, 0, w - 4, 1, primary ? 0xbaffff : danger ? RED : 0x57647d);
        b.rect(1, 15, w - 2, 1, primary ? 0x709bb5 : danger ? 0x44242d : kind == Kind.WEAK ? 0x1a1f2e : 0x283041);
        label = fit(label, w - 6, BODY, primary);
        b.label((w - scope.width(label, BODY, primary)) / 2, 5, label, BODY,
            primary ? INK : danger ? 0xffcbc4 : kind == Kind.WEAK ? RED : WHITE, primary);
        canvas.at(x, height - 23, Node.target(label, action, b.canvas.build()).key(key).hint(hint));
    }

    void card(int index, int w, BackupMetadata row, Text reason, Text age, Text hint, A action) {
        int pitch = Math.min(27, (height - 22 - listTop) / 4);
        int h = Math.min(24, pitch - 1);
        int top = (h - 16) / 2;
        var c = new SnowPanel<A>(scope, w, h);
        boolean death = "DEATH".equalsIgnoreCase(row.getBackupReason());
        int accent = death ? GOLD : ICE;
        c.tile(0, 0, w, h, death ? 0x433441 : CARD);
        c.rect(7, 0, 1, h, death ? GOLD : 0x637696);
        c.rect(6, 7, 3, 3, accent);
        c.rect(5, 8, 5, 1, accent);
        c.rect(7, 6, 1, 5, accent);
        String stamp = row.getFormattedTime();
        int split = stamp.indexOf(' ');
        Text date = Text.plain(stamp.substring(0, split));
        c.label(16, top, Text.plain(stamp.substring(split + 1)), MEDIUM, death ? GOLD : WHITE, true);
        c.label(16, top + 9, date, SMALL, MUTED, false);
        c.right(w - 7, top, fit(reason, w - 80, BODY, false), BODY, death ? GOLD : MUTED, false);
        // The two-column cards keep the age in the hint. A full row has room beside the date.
        age = fit(age, 180, SMALL, false);
        int ageX = 16 + scope.width(date, SMALL, false) + 10;
        if (w == 288 && ageX + scope.width(age, SMALL, false) <= w - 7) {
            c.label(ageX, top + 9, age, SMALL, MUTED, false);
        }
        canvas.at(index % 2 * 146, listTop + index / 2 * pitch,
            Node.target(Text.plain(stamp), action, c.canvas.build()).key("row-" + row.getId()).hint(hint));
    }

    void arrow(int x, int y, boolean next, int color) {
        int tail = x + (next ? 0 : 2);
        rect(tail, y, 1, 2, color);
        rect(tail, y + 3, 1, 2, color);
        rect(x + 1, y + 1, 1, 3, color);
        rect(x + (next ? 2 : 0), y + 2, 1, 1, color);
    }

    void pageKey(boolean next, Text label, A action) {
        var b = new SnowPanel<A>(scope, 27, 16);
        b.tile(0, 0, 27, 16, action == null ? CARD : 0x30394f);
        b.arrow(12, 6, next, action == null ? 0xafbcd4 : ICE);
        Node<A> button = b.canvas.build();
        if (action != null) button = Node.target(label, action, button).key(next ? "pager.NEXT" : "pager.PREVIOUS");
        canvas.at(next ? 261 : 182, 140, button);
    }

    private static Node<?> landscape() {
        var p = new SnowPanel<Void>(null, 76, 25);
        p.rect(5, 14, 66, 11, 0x34557a);
        p.rect(11, 17, 54, 8, 0x6183a2);
        p.rect(17, 20, 42, 5, 0xb0ddf1);
        for (int i = 0; i < 7; i++) {
            p.rect(3 + (i * 17 + 7) % 70, 2 + i * 7 % 16, i % 2 + 1, 1, i % 2 == 0 ? 0x6183a2 : ICE);
        }
        p.tile(36, 3, 8, 8, 0xffedba);
        for (int i = 0; i < 2; i++) {
            int x = 23 + i * 32, h = 12 + i * 2;
            for (int k = h; k > 0; k -= 2) {
                p.rect(x - k, 23 - h + k, 2 * k, 2, k > 4 ? 0x34557a : i == 0 ? 0xcae0f4 : 0xf6f4ff);
            }
        }
        p.rect(44, 17, 13, 7, INK);
        for (int j = 0; j < 4; j++) p.rect(42 + 2*j, 16 - j*2, 17 - 4*j, 2, INK);
        p.rect(46, 19, 2, 3, 0xffdc81);
        p.rect(53, 19, 2, 3, 0xffdc81);
        p.rect(0, 23, 12, 2, INK);
        p.rect(58, 23, 18, 2, INK);
        int[] heights = {13, 18, 11, 8, 10, 16};
        for (int i = 0; i < heights.length; i++) {
            int x = i < 4 ? 5 + i * 5 : 65 + (i - 4) * 5, h = heights[i], step = (h - 3) / 3;
            p.rect(x - 1, 25 - h, 2, h, INK);
            for (int k = 1; k <= 3; k++) p.rect(x - k, 27 - h + (k - 1) * step, 2*k, step, INK);
        }
        return p.canvas.build();
    }
}
