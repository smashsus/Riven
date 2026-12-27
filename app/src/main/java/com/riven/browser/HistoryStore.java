package com.riven.browser;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.util.ArrayList;
import java.util.List;

/** SQLite storage for browsing history and bookmarks. */
public final class HistoryStore extends SQLiteOpenHelper {
    private static final String DB = "riven.db";
    private static final int VERSION = 1;

    public static final class Entry {
        public final String url;
        public final String title;
        public final long time;

        Entry(String url, String title, long time) {
            this.url = url;
            this.title = title;
            this.time = time;
        }
    }

    public HistoryStore(Context context) {
        super(context, DB, null, VERSION);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE history(id INTEGER PRIMARY KEY AUTOINCREMENT, url TEXT NOT NULL, title TEXT, ts INTEGER NOT NULL)");
        db.execSQL("CREATE INDEX idx_history_url ON history(url)");
        db.execSQL("CREATE TABLE bookmarks(url TEXT PRIMARY KEY, title TEXT, ts INTEGER NOT NULL)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        // v1 only; future migrations go here.
    }

    public synchronized void addHistory(String url, String title) {
        if (!UrlUtils.isHttp(url)) return;
        try {
            SQLiteDatabase db = getWritableDatabase();
            ContentValues cv = new ContentValues();
            cv.put("url", url);
            cv.put("title", title == null ? "" : title);
            cv.put("ts", System.currentTimeMillis());
            db.insert("history", null, cv);
        } catch (Exception ignored) {
        }
    }

    public synchronized List<Entry> history(int limit) {
        List<Entry> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().query("history", new String[]{"url", "title", "ts"},
                null, null, null, null, "ts DESC", String.valueOf(limit))) {
            while (c.moveToNext()) {
                out.add(new Entry(c.getString(0), c.getString(1), c.getLong(2)));
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    public synchronized void clearHistory() {
        try {
            getWritableDatabase().delete("history", null, null);
        } catch (Exception ignored) {
        }
    }

    public synchronized void addBookmark(String url, String title) {
        if (!UrlUtils.isHttp(url)) return;
        try {
            ContentValues cv = new ContentValues();
            cv.put("url", url);
            cv.put("title", title == null ? url : title);
            cv.put("ts", System.currentTimeMillis());
            getWritableDatabase().insertWithOnConflict("bookmarks", null, cv, SQLiteDatabase.CONFLICT_REPLACE);
        } catch (Exception ignored) {
        }
    }

    public synchronized void removeBookmark(String url) {
        try {
            getWritableDatabase().delete("bookmarks", "url = ?", new String[]{url});
        } catch (Exception ignored) {
        }
    }

    public synchronized boolean isBookmarked(String url) {
        try (Cursor c = getReadableDatabase().query("bookmarks", new String[]{"url"},
                "url = ?", new String[]{url}, null, null, null)) {
            return c.moveToFirst();
        } catch (Exception e) {
            return false;
        }
    }

    public synchronized List<Entry> bookmarks() {
        List<Entry> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().query("bookmarks", new String[]{"url", "title", "ts"},
                null, null, null, null, "ts DESC")) {
            while (c.moveToNext()) {
                out.add(new Entry(c.getString(0), c.getString(1), c.getLong(2)));
            }
        } catch (Exception ignored) {
        }
        return out;
    }
}
