package com.koncodalan.data.local;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.Query;
import java.util.List;

@Dao
public interface TripHistoryDao {

    @Insert
    void insert(TripHistoryEntity trip);

    @Query("SELECT * FROM trip_history ORDER BY timestamp DESC")
    List<TripHistoryEntity> getAllTrips();
}
