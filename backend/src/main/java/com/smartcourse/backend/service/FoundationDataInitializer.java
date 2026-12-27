package com.smartcourse.backend.service;

import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;

@Component
public class FoundationDataInitializer implements CommandLineRunner {

    private final FoundationDataService foundationDataService;

    public FoundationDataInitializer(FoundationDataService foundationDataService) {
        this.foundationDataService = foundationDataService;
    }

    @Override
    public void run(String... args) {
        foundationDataService.ensureSeedData();
    }
}