package com.ishar.kuma;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

@RunWith(AndroidJUnit4.class)
public class LibraryIndexMigrationTest {
    @Test public void versionOneMigrationPreservesSelectedRootsAndCachedRows() {
        verifyMigration(1, false);
    }

    @Test public void versionTwoMigrationPreservesRootsVideosSidecarsAndDirectoryProgress() {
        verifyMigration(2, true);
    }

    private void verifyMigration(int oldVersion, boolean includeSidecar) {
        Context context = InstrumentationRegistry.getInstrumentation().getContext();
        String databaseName = "library-index-migration-v" + oldVersion + "-" + System.nanoTime() + ".db";
        context.deleteDatabase(databaseName);
        createDatabase(context, databaseName, oldVersion, includeSidecar);
        LibraryIndex index = new LibraryIndex(context, databaseName);
        try {
            SQLiteDatabase migrated = index.getWritableDatabase();
            assertEquals(LibraryIndex.VERSION, migrated.getVersion());
            assertEquals(1, index.rootList().size());
            assertEquals("content://provider/tree/root", index.rootList().get(0));
            assertEquals(1, index.allDirs().size());
            assertEquals("Library", index.allDirs().get(0).name);
            assertEquals(includeSidecar, index.allDirs().get(0).complete);
            assertEquals(includeSidecar ? 123L : 0L, index.allDirs().get(0).attempted);
            assertEquals(1, index.media(false).size());
            assertEquals("movie.mkv", index.media(false).get(0).name);
            if (includeSidecar) {
                assertEquals(1, index.media(true).size());
                assertEquals("movie.en.srt", index.media(true).get(0).name);
            } else {
                assertTrue(index.media(true).isEmpty());
            }
        } finally {
            index.close();
            context.deleteDatabase(databaseName);
        }
    }

    private void createDatabase(Context context, String databaseName, int version, boolean includeSidecar) {
        SQLiteDatabase db = SQLiteDatabase.openOrCreateDatabase(context.getDatabasePath(databaseName), null);
        try {
            db.execSQL("CREATE TABLE roots(root TEXT PRIMARY KEY)");
            if (version == 1) {
                db.execSQL("CREATE TABLE dirs(root TEXT NOT NULL,uri TEXT NOT NULL,name TEXT,parent TEXT,PRIMARY KEY(root,uri))");
                db.execSQL("CREATE TABLE videos(root TEXT NOT NULL,uri TEXT NOT NULL,name TEXT,parent TEXT,PRIMARY KEY(root,uri))");
            } else {
                db.execSQL("CREATE TABLE dirs(root TEXT NOT NULL,uri TEXT NOT NULL,name TEXT,parent TEXT,attempted INTEGER NOT NULL DEFAULT 0,checked INTEGER NOT NULL DEFAULT 0,complete INTEGER NOT NULL DEFAULT 0,PRIMARY KEY(root,uri))");
                db.execSQL("CREATE TABLE videos(root TEXT NOT NULL,uri TEXT NOT NULL,name TEXT,parent TEXT,parent_name TEXT,size INTEGER,modified INTEGER,PRIMARY KEY(root,uri))");
                db.execSQL("CREATE TABLE sidecars(root TEXT NOT NULL,uri TEXT NOT NULL,name TEXT,parent TEXT,PRIMARY KEY(root,uri))");
            }
            db.execSQL("INSERT INTO roots(root) VALUES('content://provider/tree/root')");
            if (version == 1) {
                db.execSQL("INSERT INTO dirs(root,uri,name,parent) VALUES('content://provider/tree/root','content://provider/tree/root','Library',NULL)");
                db.execSQL("INSERT INTO videos(root,uri,name,parent) VALUES('content://provider/tree/root','content://provider/document/movie','movie.mkv','content://provider/tree/root')");
            } else {
                db.execSQL("INSERT INTO dirs(root,uri,name,parent,attempted,checked,complete) VALUES('content://provider/tree/root','content://provider/tree/root','Library',NULL,123,456,1)");
                db.execSQL("INSERT INTO videos(root,uri,name,parent,parent_name,size,modified) VALUES('content://provider/tree/root','content://provider/document/movie','movie.mkv','content://provider/tree/root','Library',1024,789)");
                if (includeSidecar) db.execSQL("INSERT INTO sidecars(root,uri,name,parent) VALUES('content://provider/tree/root','content://provider/document/subtitle','movie.en.srt','content://provider/tree/root')");
            }
            db.setVersion(version);
        } finally {
            db.close();
        }
    }
}
