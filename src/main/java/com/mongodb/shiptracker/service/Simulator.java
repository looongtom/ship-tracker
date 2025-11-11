package com.mongodb.shiptracker.service;

import com.mongodb.shiptracker.model.Boat;
import com.mongodb.shiptracker.model.Dashboard;
import com.mongodb.shiptracker.repository.TimeSeriesRepositoryImpl;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public class Simulator {
    private final List<Boat> boats;
    private final TimeSeriesRepositoryImpl timeSeriesRepositoryImpl;

    public Simulator() {
        this.boats = new ArrayList<>();
        this.timeSeriesRepositoryImpl = new TimeSeriesRepositoryImpl(); // Initialize the time series repository
    }

    public void addBoat(Boat boat) {
        boats.add(boat);
    }

    // Run the simulation until each boat reaches its destination
    public void runSimulation() {
        boolean hasActiveBoats = true;

        while (hasActiveBoats) {
            System.out.println("Simulation step");
            hasActiveBoats = false;

            // Move all boats in one step and log their locations
            Dashboard dashboard = new Dashboard(System.currentTimeMillis(), System.currentTimeMillis() + 45, UUID.randomUUID().toString());
            timeSeriesRepositoryImpl.logDashboard(dashboard); // Log the new location

            try {
                Thread.sleep(1000); // Pause for 1 second between steps to simulate real-time updates
            } catch (InterruptedException e) {
                e.printStackTrace();
            }
        }
        System.out.println("All boats have reached their destinations. Simulation complete.");
    }
}
