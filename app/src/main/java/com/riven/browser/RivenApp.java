package com.riven.browser;

import android.app.Application;

/** Application entry point. Holds process-wide singletons. */
public class RivenApp extends Application {
    private static RivenApp instance;
    private Prefs prefs;
    private AdBlocker adBlocker;
    private ExtensionManager extensionManager;
    private ArchiveManager archiveManager;
    private MediaSniffer mediaSniffer;
    private HistoryStore historyStore;
    private Downloader downloader;

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        prefs = new Prefs(this);
        adBlocker = new AdBlocker(this, prefs);
        extensionManager = new ExtensionManager(this, prefs);
        archiveManager = new ArchiveManager(this);
        mediaSniffer = new MediaSniffer();
        historyStore = new HistoryStore(this);
        downloader = new Downloader(this);
    }

    public static RivenApp get() {
        return instance;
    }

    public Prefs prefs() { return prefs; }
    public AdBlocker adBlocker() { return adBlocker; }
    public ExtensionManager extensionManager() { return extensionManager; }
    public ArchiveManager archiveManager() { return archiveManager; }
    public MediaSniffer mediaSniffer() { return mediaSniffer; }
    public HistoryStore historyStore() { return historyStore; }
    public Downloader downloader() { return downloader; }
}
