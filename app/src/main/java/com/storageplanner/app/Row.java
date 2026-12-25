package com.storageplanner.app;

import com.storageplanner.core.AppItem;
import com.storageplanner.core.FileItem;
import com.storageplanner.core.Option;
import com.storageplanner.core.Unit;

import java.util.ArrayList;
import java.util.List;

/** One item of the details screen and the Installed apps list: a file or an app, with the units that concern it. */
public final class Row {
    public final FileItem file;
    public final AppItem app;
    public final List<Unit> units = new ArrayList<Unit>();
    /** How to find this row again after process death: "file:<rel>" or "app:<pkg>". */
    public final String ref;

    private Row(FileItem f, AppItem a, String ref) { file = f; app = a; this.ref = ref; }

    public static Row forFile(FileItem f) {
        Row r = new Row(f, null, "file:" + f.rel);
        Unit u = Session.unitById.get(f.rel);
        if (u != null) r.units.add(u);
        return r;
    }

    public static Row forApp(AppItem a) {
        Row r = new Row(null, a, "app:" + a.pkg);
        Unit u = Session.appUnit(a), c = Session.cacheUnit(a);
        if (u != null) r.units.add(u);
        if (c != null) r.units.add(c);
        return r;
    }

    /** Rebuilds a row from its ref against the current Session, or null if it no longer exists. */
    public static Row fromRef(String ref) {
        if (ref.startsWith("unit:")) {                     // saved by 4.6.1 and earlier: one unit of a file or an app
            String id = ref.substring(5);
            ref = id.startsWith("app:") ? id : id.startsWith("cache:") ? "app:" + id.substring(6) : "file:" + id;
        }
        if (ref.startsWith("file:")) {
            FileItem f = Session.fileByRel.get(ref.substring(5));
            return f != null ? forFile(f) : null;
        }
        if (ref.startsWith("app:") && Session.result != null) {
            String pkg = ref.substring(4);
            for (AppItem a : Session.result.apps) if (a.pkg.equals(pkg)) return forApp(a);
        }
        return null;
    }

    public String title() { return file != null ? file.name() : app.label; }

    /** Whether anything is suggested for it. */
    public boolean flagged() {
        for (Unit u : units) for (Option o : u.options) if (o.suggest) return true;
        return false;
    }

    public long size() {
        if (file != null) return file.size;
        return app.codeBytes + app.dataBytes + app.cacheBytes;
    }

    public String folder() {
        if (file == null) return "";
        int i = file.rel.lastIndexOf('/');
        return i < 0 ? "Internal storage" : file.rel.substring(0, i);
    }

    // ---- an app's place in the plan (a file's is its PlanStore entry)
    public boolean appKept() {
        for (Unit u : units) if (Session.kept.contains(u.id)) return true;
        return false;
    }

    public boolean appApproved() {
        for (Unit u : units) if (PlanStore.appApproved(u)) return true;
        return false;
    }

    /** What the plan does with this app: the app itself first, then its cache; empty when you keep it. */
    public List<Option> appPlan() {
        List<Option> l = new ArrayList<Option>();
        if (!appKept()) for (Unit u : units) { Option o = PlanStore.appOption(u); if (o != null) l.add(o); }
        return l;
    }
}
