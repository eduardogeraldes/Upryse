package app.treinos;

import android.app.Application;

/** Android always starts here, whatever it opens the app for: the screen, the morning notification, the widget or the end of a rest. */
public final class App extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        Lingua.abrir(this);
    }
}
