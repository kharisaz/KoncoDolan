package com.koncodalan.data.local;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.Query;
import java.util.List;

@Dao
public interface TripHistoryDao {

    @Insert
    long insert(TripHistoryEntity trip);

    @Query("UPDATE trip_history SET aiDebriefJson = :json WHERE id = :id")
    void updateAiDebrief(int id, String json);

    @Query("SELECT * FROM trip_history ORDER BY timestamp DESC")
    List<TripHistoryEntity> getAllTrips();

    @Query("DELETE FROM trip_history")
    void deleteAll();
}
