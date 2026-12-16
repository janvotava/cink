package cz.cink.app;

import android.app.Application;

public final class App extends Application {
    private static App instance;
    private Db db;
    private Settings settings;

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        settings = new Settings(this);
        db = new Db(this);
        SendService.start(this);
    }

    static Db db() {
        return instance.db;
    }

    static Settings settings() {
        return instance.settings;
    }
}
