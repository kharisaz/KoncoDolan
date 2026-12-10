package com.koncodalan.data.local;

import android.content.Context;
import androidx.annotation.NonNull;
import androidx.room.Database;
import androidx.room.Room;
import androidx.room.RoomDatabase;
import androidx.room.migration.Migration;
import androidx.sqlite.db.SupportSQLiteDatabase;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@Database(entities = {TripHistoryEntity.class}, version = 5, exportSchema = false)
public abstract class AppDatabase extends RoomDatabase {

    private static volatile AppDatabase INSTANCE;
    public static final ExecutorService databaseWriteExecutor = Executors.newFixedThreadPool(2);

    static final Migration MIGRATION_3_4 = new Migration(3, 4) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            db.execSQL("ALTER TABLE trip_history ADD COLUMN role TEXT");
            db.execSQL("ALTER TABLE trip_history ADD COLUMN vehicleType TEXT");
            db.execSQL("ALTER TABLE trip_history ADD COLUMN hazardCount INTEGER NOT NULL DEFAULT 0");
            db.execSQL("ALTER TABLE trip_history ADD COLUMN aiDebriefJson TEXT");
        }
    };

    static final Migration MIGRATION_4_5 = new Migration(4, 5) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            db.execSQL("ALTER TABLE trip_history ADD COLUMN routeTraceJson TEXT");
        }
    };

    public abstract TripHistoryDao tripHistoryDao();

    public static AppDatabase getInstance(Context context) {
        if (INSTANCE == null) {
            synchronized (AppDatabase.class) {
                if (INSTANCE == null) {
                    INSTANCE = Room.databaseBuilder(
                            context.getApplicationContext(),
                            AppDatabase.class,
                            "koncodalan_db"
                    )
                            .addMigrations(MIGRATION_3_4, MIGRATION_4_5)
                            .fallbackToDestructiveMigrationFrom(1, 2)
                            .build();
                }
            }
        }
        return INSTANCE;
    }
}
