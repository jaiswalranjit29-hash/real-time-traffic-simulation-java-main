# Real-Time Traffic Simulation

A Java Swing desktop application for real-time traffic simulation using [SUMO](https://eclipse.dev/sumo/) (Simulation of Urban MObility) via TraCI protocol.

## Overview

This application provides an interactive GUI to:
- Visualize SUMO road networks in real-time
- Monitor live traffic metrics (vehicle count, wait time, congestion, throughput)
- Control traffic lights manually or with rule-based automation
- Inject vehicles (cars, trucks, buses, ambulances) into the simulation
- Generate long route variants for traffic variety
- Export simulation data to CSV and PDF
- Apply visual effects (night mode, rain, heatmap)

## Prerequisites

- **Java 25 LTS** (or Java 17+ if compiling from source with target 17)
- **SUMO** installed and in system PATH (`sumo-gui` command must be available)
- **Maven 3.9+** (for building from source)

### SUMO Installation

**Windows:**
1. Download SUMO from https://eclipse.dev/sumo/download/
2. Add `C:\path\to\sumo\bin` to your system PATH
3. Verify: open cmd and run `sumo-gui --version`

**Linux (Ubuntu/Debian):**
```bash
sudo apt install sumo sumo-tools sumo-doc
export PATH=$PATH:/usr/share/sumo/bin
```

## Project Structure

```
src/main/java/org/example/
├── Main.java              # Application entry point
├── GUI.java               # Swing UI (dark premium theme)
├── LiveConnectionSumo.java # SUMO TraCI connection & simulation loop
├── VehicleInjection.java   # Route loading & vehicle spawning
├── TrafficControl.java     # Traffic light control (manual + rule-based)
├── MapVisualisation.java   # Map rendering, TrendChart, MapPanel
├── SoundManager.java       # Audio (ambient sounds, click effects)
└── Logging.java           # Logging setup (console + file)
```

## Quick Start

### Option 1: Run Pre-built JAR

```bash
# Ensure SUMO is in PATH
java -jar target/sumo-libtraci-demo-1.0-SNAPSHOT.jar
```

### Option 2: Build from Source

```bash
mvn clean package
java -jar target/sumo-libtraci-demo-1.0-SNAPSHOT.jar
```

### Required Files

The application expects these files in the working directory:

```
.
├── sumo/
│   ├── final.sumocfg      # SUMO configuration file
│   ├── final.net.xml      # Road network file
│   └── final.rou.xml      # Route/trip definitions
└── sounds/                # Audio files (optional)
    ├── t1_click.mp3
    ├── rain_loop.mp3
    ├── siren_loop.mp3
    ├── traffic_hum.mp3
    └── ...
```

## SUMO Configuration (sumo/final.sumocfg)

```xml
<?xml version="1.0" encoding="UTF-8"?>
<configuration>
    <input>
        <net-file value="final.net.xml"/>
        <route-files value="final.rou.xml"/>
    </input>
    <time>
        <begin value="0"/>
    </time>
</configuration>
```

## Usage Guide

### Starting Simulation

1. Launch the application
2. Click **▶ Start** to begin SUMO simulation
3. Routes and traffic lights will populate automatically

### Injecting Vehicles

1. Select a **Scenario** from the dropdown (Routes 1-6)
2. Enter number of vehicles in the text field
3. Click vehicle type button:
   - **🚗 Car** - Standard passenger vehicles
   - **🚛 Truck** - Heavy vehicles
   - **🚌 Bus** - Long vehicles
   - **🚑 Amb** - Emergency vehicles (spawns 1 at a time)

### Traffic Light Control

**Manual Mode:**
1. Select a traffic light from dropdown (t1, t2, t3...)
2. Click **🔴 Red** or **🟢 Green** to force state
3. Click **🔄 Reset** to restore original program

**Rule-Based Mode:**
1. Enable **Rule-based TLS** checkbox
2. Logic: When vehicles are waiting → hold red for 6s → green for 12s → repeat

### Map Interactions

| Action | Control |
|--------|---------|
| Pan | Left-click + drag |
| Rotate | Right-click + drag |
| Zoom | Mouse wheel |
| Reset View | Double-click or press `R` |
| Track Vehicle | Single-click on vehicle |
| Add Roadblock | Enable Roadblock Mode, click on road |

### Visual Effects

| Effect | Description |
|--------|-------------|
| 🌙 Night Mode | Dark background with building windows lit |
| 🌧 Rain Weather | Rain overlay animation |
| 🔥 Heatmap | Color-coded vehicle speeds (red=slow, green=fast) |

### Export Data

- **📊 Export CSV** - Saves metrics log (time, vehicle counts, wait times, etc.)
- **📄 Export PDF** - Generates summary report with chart image

## Features

### Real-Time Metrics

| Metric | Description |
|--------|-------------|
| Active Vehicles | Total vehicles in simulation |
| Visible Vehicles | Vehicles matching current filters |
| Avg Wait Time | Average waiting time at traffic lights |
| Congestion Index | Ratio of stopped vehicles |
| Throughput | Vehicles arriving per hour (5-min window) |
| Mean Speed | Average speed across all vehicles |

### Route Variants

The application generates 4 route variants (A/B/C/D) per scenario:
- **A**: 30% probability (longest route)
- **B**: 40% probability
- **C**: 20% probability
- **D**: 10% probability (shortest route)

This creates realistic traffic distribution rather than all vehicles taking the same path.

### Sound System

Ambient sounds adapt to simulation state:
- **Traffic hum**: Active when vehicles present
- **Rain**: When rain mode enabled
- **Siren**: When ambulance in simulation
- **Click sounds**: Traffic light interactions

Volume scales with vehicle count (logarithmic).

## Architecture

### Threading Model

```
Main Thread          # Application startup
    ↓
GUI Thread (EDT)     # Swing event dispatch
    ↓
SUMO Simulation Thread # LiveConnectionSumo.run()
                        - Steps simulation
                        - Collects metrics
                        - Updates UI via SwingUtilities.invokeLater()
```

### Key Design Patterns

1. **Singleton**: `SoundManager`, `Logging`
2. **ConcurrentHashMap**: Thread-safe vehicle/TLS state sharing
3. **Reflection**: Version-compatible TraCI API calls
4. **Swing Worker**: UI remains responsive during simulation

## Dependencies

| Library | Version | Purpose |
|---------|---------|---------|
| libtraci | 1.24.0 | SUMO TraCI Java binding |
| mp3spi | 1.9.5.4 | MP3 audio decoding |
| jlayer | 1.0.1.4 | MP3 codec |
| tritonus-share | 0.3.7.4 | Audio format support |

## Troubleshooting

### "Missing SUMO config file"
- Ensure `sumo/final.sumocfg` exists in working directory
- Check file is readable

### "SUMO not found"
- Verify SUMO is in system PATH
- Run `sumo-gui --version` in terminal

### Application hangs at "Simulation Idle"
- SUMO may be waiting for GUI to load
- Check if SUMO window appeared (if using GUI mode)

### No audio
- Ensure `/sounds/` folder exists with audio files
- Check console for sound loading warnings

## Building

```bash
# Compile
mvn clean compile

# Run tests
mvn test

# Package JAR with dependencies
mvn package

# Skip tests
mvn package -DskipTests
```

## License

This project uses Eclipse SUMO which is licensed under the Eclipse Public License 2.0.
