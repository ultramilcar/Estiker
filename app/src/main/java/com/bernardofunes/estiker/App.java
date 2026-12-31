package com.bernardofunes.estiker;

import android.app.Application;
import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class App extends Application {
    static final Handler UI = new Handler(Looper.getMainLooper());
    /** Trabajo pesado, de uno en uno y con pila amplia para el núcleo nativo. */
    static final ExecutorService TRABAJO = Executors.newSingleThreadExecutor(
            r -> new Thread(null, r, "trabajo", 16 << 20));
    /** Miniaturas y consultas cortas. */
    static final ExecutorService LIGERO = Executors.newFixedThreadPool(2);

    @Override
    public void onCreate() {
        super.onCreate();
        LIGERO.execute(() -> {
            File[] fs = getCacheDir().listFiles();
            if (fs != null) for (File f : fs) if (f.isFile()) f.delete();
        });
    }
}
