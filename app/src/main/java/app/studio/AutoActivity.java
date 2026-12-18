package app.studio;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.TimePickerDialog;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Auto mode settings: what Studio makes by itself, and when. */
public class AutoActivity extends Activity {
    private LinearLayout list;
    private TextView nextView;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(Ui.BG);
        sv.setFillViewport(true);
        LinearLayout col = Ui.col(this);
        int p = Ui.dp(this, 18);
        col.setPadding(p, p, p, Ui.dp(this, 48));
        sv.addView(col);

        col.addView(Ui.text(this, "⚡ تلقائي", 26, Ui.TXT, true));
        TextView how = Ui.text(this, "في كل ميعاد، Studio بيختار الموضوع ويعمل الفيديو بالشكل والأماكن اللي حفظتها في القسم، "
                + "قبل الميعاد بشوية. لما يخلص يجيلك إشعار «الفيديو جاهز» — تضغط عليه، تفتحه في يوتيوب، تضيف صوت لو عايز، وتنشر.\n"
                + "بيشتغل بس لو فيه إنترنت والبطارية فوق ٢٠٪ (أو الموبايل على الشاحن)، وإلا يحاول تاني بعد ربع ساعة.",
                13, Ui.MUTE, false);
        col.addView(how);
        Ui.margins(this, how, 0, 6, 0, 0);
        nextView = Ui.text(this, "", 13, 0xFF9BE7C4, true);
        col.addView(nextView);
        Ui.margins(this, nextView, 0, 10, 0, 0);

        list = Ui.col(this);
        col.addView(list);
        TextView add = Ui.button(this, "+ أضف فيديو تلقائي", true, v -> addJob());
        col.addView(add);
        Ui.margins(this, add, 0, 16, 0, 0);

        setContentView(sv);
        Scroll.keep(sv, "auto");
        fill();
        Fonts.follow(sv);
    }

    static String nextText(Context c) {
        Object[] n = Auto.next(c, System.currentTimeMillis());
        if (n == null) return "مفيش فيديوهات تلقائية لسه";
        Auto.Job j = (Auto.Job) n[2];
        return "الجاي: " + j.name() + " — جاهز " + new SimpleDateFormat("EEEE h:mm a", new Locale("ar")).format(new Date((long) n[0]));
    }

    /** Rebuilds the job cards in place (the page stays where it is). */
    private void fill() {
        list.removeAllViews();
        nextView.setText(nextText(this));
        List<Auto.Job> jobs = Auto.jobs(this);
        for (Auto.Job j : jobs) list.addView(card(j));
        Fonts.follow(list);
    }

    private android.view.View card(Auto.Job j) {
        LinearLayout c = Ui.col(this);
        int p = Ui.dp(this, 14);
        c.setPadding(p, p, p, p);
        c.setBackground(Ui.round(this, Ui.CARD, 18));

        LinearLayout top = Ui.row(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(Ui.text(this, j.name(), 17, j.on ? Ui.TXT : Ui.MUTE, true), Ui.weight(1));
        Switch sw = new Switch(this);
        sw.setChecked(j.on);
        sw.setOnCheckedChangeListener((v, on) -> edit(j.id, x -> x.on = on));
        top.addView(sw);
        c.addView(top);

        // posting times
        LinearLayout times = Ui.row(this);
        Collections.sort(j.times);
        for (String t : j.times) {
            TextView chip = Ui.chip(this, pretty(t) + "  ✕", true, v -> edit(j.id, x -> x.times.remove(t)));
            times.addView(chip);
            Ui.margins(this, chip, 0, 0, 6, 0);
        }
        TextView plus = Ui.chip(this, "+ ميعاد", false, v -> pickTime(j.id));
        times.addView(plus);
        LinearLayout inner = times;
        android.widget.HorizontalScrollView hs = Ui.strip(this, inner);
        c.addView(hs);
        Ui.margins(this, hs, 0, 10, 0, 0);

        // how early
        LinearLayout leads = Ui.row(this);
        leads.setGravity(Gravity.CENTER_VERTICAL);
        leads.addView(Ui.text(this, "يجهز قبل الميعاد بـ", 13, Ui.MUTE, false));
        for (int m : new int[]{15, 30, 60, 120}) {
            TextView ch = Ui.chip(this, m < 60 ? m + " د" : (m / 60) + " س", j.lead == m, v -> edit(j.id, x -> x.lead = m));
            leads.addView(ch);
            Ui.margins(this, ch, 6, 0, 0, 0);
        }
        android.widget.HorizontalScrollView ls = Ui.strip(this, leads);
        c.addView(ls);
        Ui.margins(this, ls, 0, 10, 0, 0);

        LinearLayout acts = Ui.row(this);
        TextView now = Ui.button(this, "اعمله دلوقتي (تجربة)", false, v -> {
            Intent s = new Intent(this, AutoService.class).putExtra("job", j.id).putExtra("slot", 0L);
            startForegroundService(s);
            Toast.makeText(this, AutoService.running ? "اتضاف للطابور — هيتعمل بعد اللي شغال" : "بدأ — تابعه من الإشعار", Toast.LENGTH_LONG).show();
        });
        acts.addView(now, Ui.weight(1));
        TextView del = Ui.button(this, "حذف", false, v -> new AlertDialog.Builder(this)
                .setMessage("تحذف «" + j.name() + "»؟")
                .setPositiveButton("حذف", (d, w) -> {
                    List<Auto.Job> all = Auto.jobs(this);
                    all.removeIf(x -> x.id.equals(j.id));
                    Auto.save(this, all);
                    fill();
                })
                .setNegativeButton("لا", null).show());
        acts.addView(del);
        Ui.margins(this, del, 8, 0, 0, 0);
        c.addView(acts);
        Ui.margins(this, acts, 0, 12, 0, 0);

        Ui.margins(this, c, 0, 14, 0, 0);
        return c;
    }

    private interface Change { void on(Auto.Job j); }

    private void edit(String id, Change ch) {
        List<Auto.Job> all = Auto.jobs(this);
        for (Auto.Job x : all) if (x.id.equals(id)) ch.on(x);
        Auto.save(this, all);
        fill();
    }

    private void addJob() {
        new AlertDialog.Builder(this)
                .setTitle("يعمل إيه لوحده؟")
                .setItems(Auto.KIND_NAMES, (d, w) -> {
                    Auto.Job j = new Auto.Job();
                    j.kind = Auto.KINDS[w];
                    List<Auto.Job> all = Auto.jobs(this);
                    all.add(j);
                    Auto.save(this, all);
                    fill();
                    pickTime(j.id);
                }).show();
    }

    private void pickTime(String id) {
        new TimePickerDialog(this, (v, h, m) -> edit(id, x -> {
            String t = String.format(Locale.US, "%02d:%02d", h, m);
            if (!x.times.contains(t)) x.times.add(t);
        }), 20, 0, false).show();
    }

    private static String pretty(String hhmm) {
        try {
            String[] p = hhmm.split(":");
            int h = Integer.parseInt(p[0]), m = Integer.parseInt(p[1]);
            return String.format(Locale.US, "%d:%02d %s", h % 12 == 0 ? 12 : h % 12, m, h < 12 ? "ص" : "م");
        } catch (Exception e) { return hhmm; }
    }
}
