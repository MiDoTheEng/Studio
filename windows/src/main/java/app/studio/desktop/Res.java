package app.studio.desktop;

import java.io.FileNotFoundException;
import java.io.InputStream;

/** The files that ship inside the app (the Android app's assets, plus the Windows fonts). */
final class Res {
    private Res() {}

    static InputStream open(String name) throws FileNotFoundException {
        InputStream in = Res.class.getResourceAsStream("/" + name);
        if (in == null) throw new FileNotFoundException(name);
        return in;
    }
}
