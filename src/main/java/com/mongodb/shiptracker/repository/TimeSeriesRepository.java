package com.mongodb.shiptracker.repository;

import com.mongodb.shiptracker.model.Dashboard;
import com.mongodb.shiptracker.model.Location;
import org.bson.Document;

import java.util.List;
import java.util.concurrent.BlockingQueue;

public interface TimeSeriesRepository {
    void logBoatLocation(String boatId, Location location);
    void logDashboard(Dashboard dashboard);
    void saveBatchData(BlockingQueue<Dashboard> dashboard);
    List<Document> calculateTotalDistanceTraveled();
}
