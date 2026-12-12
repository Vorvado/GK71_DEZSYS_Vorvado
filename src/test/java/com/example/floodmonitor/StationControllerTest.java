package com.example.floodmonitor;

import com.example.floodmonitor.service.SimulationService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.notNullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {"simulation.enabled=false", "simulation.seed=42"})
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class StationControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private SimulationService simulationService;

    @Test
    void listsDefaultStationsWithLatestMeasurement() throws Exception {
        simulationService.tick();
        mockMvc.perform(get("/api/v1/stations").accept(MediaType.APPLICATION_JSON))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()", is(5)))
            .andExpect(jsonPath("$[0].id", is("ST-001")))
            .andExpect(jsonPath("$[0].stationName", is("Wien")))
            .andExpect(jsonPath("$[0].river", is("Donau")))
            .andExpect(jsonPath("$[0].waterLevel", notNullValue()))
            .andExpect(jsonPath("$[0].warningLevel", is("NORMAL")))
            .andExpect(jsonPath("$[4].active", is(false)))
            .andExpect(jsonPath("$[4].warningLevel", is("UNKNOWN")));
    }

    @Test
    void unknownStationReturns404() throws Exception {
        mockMvc.perform(get("/api/v1/stations/ST-999").accept(MediaType.APPLICATION_JSON))
            .andExpect(status().isNotFound());
    }

    @Test
    void postStationStoresItAndReturnsCreatedResource() throws Exception {
        mockMvc.perform(post("/api/v1/stations")
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "name": "Krems",
                      "river": "Donau",
                      "latitude": 48.41,
                      "longitude": 15.60,
                      "normalWaterLevel": 250,
                      "warningWaterLevel": 400,
                      "criticalWaterLevel": 500,
                      "normalFlowRate": 1800
                    }
                    """))
            .andExpect(status().isCreated())
            .andExpect(header().string("Location", "http://localhost/api/v1/stations/ST-006"))
            .andExpect(jsonPath("$.id", is("ST-006")))
            .andExpect(jsonPath("$.stationName", is("Krems")));

        mockMvc.perform(get("/api/v1/stations/ST-006").accept(MediaType.APPLICATION_JSON))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.stationName", is("Krems")));

        mockMvc.perform(get("/api/v1/stations/count"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$", is(6)));
    }

    @Test
    void invalidThresholdsReturn400() throws Exception {
        mockMvc.perform(post("/api/v1/stations")
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.APPLICATION_JSON)
                .content("""
                    {"name": "X", "river": "Donau", "latitude": 48, "longitude": 15,
                     "normalWaterLevel": 500, "warningWaterLevel": 400, "criticalWaterLevel": 600}
                    """))
            .andExpect(status().isBadRequest());
    }
}
