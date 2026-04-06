# Architecture Documentation

## System Overview

```
┌─────────────────────────────────────────────────────────────────┐
│                        Application Entry                         │
│                           Main.java                              │
└──────────────────────────────┬──────────────────────────────────┘
                               │
                    ┌──────────▼──────────┐
                    │   Initialization     │
                    │  - Validate SUMO cfg│
                    │  - Load trip routes  │
                    │  - Init map bounds   │
                    └──────────┬───────────┘
                               │
                    ┌──────────▼───────────┐
                    │   GUI.launch()        │
                    │   org.example.GUI     │
                    └──────────┬───────────┘
                               │
           ┌───────────────────┼───────────────────┐
           │                   │                   │
    ┌──────▼──────┐    ┌───────▼───────┐   ┌──────▼──────┐
    │   Controls  │    │  MapPanel     │   │  Metrics    │
    │   Panel     │    │  (Center)     │   │  Panel      │
    │   (West)    │    │               │   │  (East)     │
    └─────────────┘    └───────┬───────┘   └─────────────┘
                               │
                    ┌──────────▼───────────┐
                    │  LiveConnectionSumo  │
                    │  (Simulation Thread) │
                    └──────────┬───────────┘
                               │
        ┌──────────────────────┼──────────────────────┐
        │                      │                      │
┌───────▼───────┐    ┌─────────▼──────┐    ┌───────▼────────┐
│   SUMO GUI    │    │  MapVisualis.   │    │  SoundManager  │
│  (sumo-gui)  │    │  (Rendering)    │    │  (Audio)       │
└───────────────┘    └─────────────────┘    └────────────────┘
```

## Component Diagram

```
┌──────────────────────────────────────────────────────────────────┐
│                           Main.java                               │
│  Responsibilities:                                                │
│  - Validates SUMO config                                          │
│  - Loads trip routes from .rou.xml                                │
│  - Initializes map bounds from .net.xml                           │
│  - Launches GUI                                                    │
└──────────────────────────────────────────────────────────────────┘

┌──────────────────────────────────────────────────────────────────┐
│                           GUI.java                                │
│  Responsibilities:                                                │
│  - Builds dark-themed Swing UI (1320x750)                         │
│  - Creates: Controls Panel, MapPanel, Metrics Panel               │
│  - Wires all button/action listeners                             │
│  - Passes TrafficControl to LiveConnectionSumo                   │
│                                                                   │
│  Key UI Components:                                               │
│  - VehicleFilter: show/hide by type + speed threshold           │
│  - Speed Slider: 1x-10x simulation speed                          │
│  - Route Dropdown: pre-populated after SUMO starts              │
│  - TLS Controls: Manual (Red/Green/Reset) + Rule-based checkbox │
│  - Visual FX: Night, Rain, Heatmap toggles                       │
└──────────────────────────────────────────────────────────────────┘
           │
           │ creates
           ▼
┌──────────────────────────────────────────────────────────────────┐
│                    LiveConnectionSumo                             │
│  Responsibilities:                                                │
│  - Manages SUMO simulation lifecycle                              │
│  - Runs simulation loop in separate thread                        │
│  - Collects real-time metrics (vehicles, wait times, etc.)       │
│  - Updates UI via SwingUtilities.invokeLater()                   │
│                                                                   │
│  Thread Loop:                                                     │
│  1. Simulation.step() - advance SUMO                              │
│  2. trafficControl.applyPerStep() - apply TLS logic              │
│  3. Thread.sleep(sleepMs) - throttle speed                      │
│  4. Collect metrics from Vehicle.getIDList()                    │
│  5. Update MapPanel with positions/types/speeds                  │
│  6. Process roadblock command queue                              │
│  7. Update SoundManager ambient states                           │
└──────────────────────────────────────────────────────────────────┘
           │
           │ uses
           ▼
┌──────────────────────────────────────────────────────────────────┐
│                       TrafficControl                              │
│  Responsibilities:                                                │
│  - Reads TLS IDs from SUMO (TrafficLight.getIDList())            │
│  - Manual mode: Force Red/Green/Reset per TLS                    │
│  - Rule-based mode: Auto cycle based on vehicle demand           │
│                                                                   │
│  State Machines:                                                  │
│  - ManualTlsMode: NONE | FORCE_RED | FORCE_GREEN                 │
│  - RulePhase: AUTO | HOLD_RED | HOLD_GREEN                       │
│                                                                   │
│  Key Methods:                                                     │
│  - applyPerStep(simTime) - called every simulation step         │
│  - forceTrafficLightRed/Green(tlsId) - manual override         │
│  - resetAllForcedTrafficLights() - restore all to auto          │
│  - buildTlsStatusString() - HTML status for UI label           │
└──────────────────────────────────────────────────────────────────┘

┌──────────────────────────────────────────────────────────────────┐
│                     VehicleInjection                               │
│  Responsibilities:                                                │
│  - Parses .rou.xml to extract trips (from/to/via edges)         │
│  - Builds "long variants" (A/B/C/D) using findRoute            │
│  - Installs routes into SUMO via Route.add()                    │
│  - Injects vehicles via Vehicle.add()                           │
│                                                                   │
│  Route Variant Generation:                                        │
│  - Uses via-point algorithm: start → via1 → via2 → end         │
│  - Branch probabilities: A=30%, B=40%, C=20%, D=10%            │
│  - Caches results in variantsByScenarioType map                 │
│                                                                   │
│  Key Classes:                                                    │
│  - RouteDef: baseId, name, fromEdge, toEdge, viaEdges          │
│  - RouteVariant: routeId, label, edges[], score                │
└──────────────────────────────────────────────────────────────────┘

┌──────────────────────────────────────────────────────────────────┐
│                    MapVisualisation                               │
│  Responsibilities:                                                │
│  - Parses .net.xml to extract road geometry + TLS positions      │
│  - Renders map: background, buildings, trees, roads, TLS, vehicles│
│  - Provides MapPanel with zoom/pan/rotate interactions           │
│  - Provides TrendChartPanel with live metrics graphs            │
│                                                                   │
│  MapPanel Interactions:                                          │
│  - Left drag: Pan view                                           │
│  - Right drag: Rotate view                                       │
│  - Wheel: Zoom (centered on cursor)                             │
│  - Double-click/R: Reset view                                    │
│  - Single click: Track vehicle                                    │
│  - Roadblock mode + click: Toggle roadblock                     │
│                                                                   │
│  Visual Layers (paint order):                                    │
│  1. Background (grass terrain)                                   │
│  2. Buildings (3D isometric with windows)                       │
│  3. Trees (circles with shadow)                                │
│  4. Roads (outline → shoulder → surface → markings)            │
│  5. Roadblocks (red overlay)                                    │
│  6. Traffic Lights (3-light signals with glow)                  │
│  7. Vehicles (car/truck/bus/ambulance with rotation)           │
│  8. Rain overlay (when enabled)                                 │
└──────────────────────────────────────────────────────────────────┘

┌──────────────────────────────────────────────────────────────────┐
│                       SoundManager                                 │
│  Responsibilities:                                                │
│  - Manages audio loops (rain, siren, traffic hum)               │
│  - Plays one-shot sounds (traffic light clicks)                │
│  - Dynamic volume based on vehicle count                        │
│                                                                   │
│  Audio Loops:                                                    │
│  - rain_loop.mp3: When IS_RAIN_MODE = true                     │
│  - siren_loop.mp3: When any ambulance in simulation             │
│  - traffic_hum.mp3: When active vehicles > 0                   │
│                                                                   │
│  Volume Control:                                                │
│  - Manual: User slider (0-100%)                                 │
│  - Auto: Scales with vehicle count (logarithmic, 0-50+ vehicles)│
│  - Final = manualVolume × vehicleMultiplier                     │
└──────────────────────────────────────────────────────────────────┘

┌──────────────────────────────────────────────────────────────────┐
│                         Logging                                    │
│  Responsibilities:                                                │
│  - Centralized logging to console + file                        │
│  - Console: INFO and above                                       │
│  - File (traffic_sim.log): ALL levels                          │
│  - Log rotation: 1MB per file, 3 files kept                     │
│                                                                   │
│  Format: `2024-01-15 10:30:45 | INFO    | Main | Logger ready`  │
└──────────────────────────────────────────────────────────────────┘
```

## Data Flow

```
┌─────────────┐     ┌──────────────┐     ┌─────────────────┐
│  SUMO GUI   │────▶│  libtraci    │────▶│ LiveConnection  │
│  (Process)  │◀────│  (TCP/IP)    │◀────│    Sumo         │
└─────────────┘     └──────────────┘     └────────┬────────┘
                                                  │
                              ┌───────────────────┼───────────────────┐
                              │                   │                   │
                              ▼                   ▼                   ▼
                    ┌──────────────┐    ┌──────────────┐    ┌──────────────┐
                    │  MapPanel    │    │   Metrics    │    │ SoundManager │
                    │  (Positions) │    │   (Labels)   │    │   (Audio)    │
                    └──────────────┘    └──────────────┘    └──────────────┘
                              │                   │
                              ▼                   ▼
                    ┌──────────────────────────────────────┐
                    │           GUI Thread (EDT)           │
                    │  SwingUtilities.invokeLater() batches │
                    └──────────────────────────────────────┘
```

## Class Responsibilities Matrix

| Class | Responsibilities | Public API Key Methods |
|-------|-----------------|----------------------|
| `Main` | Entry point, validation, data init | `main()` |
| `GUI` | UI construction, event wiring | `launch()`, `FILTER` |
| `LiveConnectionSumo` | Simulation loop, metrics, export | `startSimulation()`, `stopSimulation()`, `exportMetricsCsv()`, `exportSummaryPdf()` |
| `VehicleInjection` | Route parsing, variant generation, injection | `loadTripRoutesFromRou()`, `injectVehicles()`, `rebuildAllowedRoutesAndDropdown()` |
| `TrafficControl` | TLS reading, manual/rule-based control | `applyPerStep()`, `forceTrafficLightRed/Green()`, `resetAllForcedTrafficLights()` |
| `MapVisualisation` | Map parsing, rendering, interactions | `initBoundsFromFiles()`, `getRoadGeoms()`, `MapPanel`, `TrendChartPanel` |
| `SoundManager` | Audio playback, volume control | `playOneShot()`, `setLoopActive()`, `setVolume()` |
| `Logging` | Logging setup | `LOG` (static Logger) |

## Threading Model

```
┌─────────────────────────────────────────────────────────────────┐
│                        Main Thread                               │
│  - Class loading                                                 │
│  - Static init (Logging, SoundManager singleton)                │
│  - Calls Main.main()                                             │
└─────────────────────────────┬───────────────────────────────────┘
                              │
                              ▼
┌─────────────────────────────────────────────────────────────────┐
│                     Swing EDT (Event Dispatch Thread)            │
│  - GUI construction (GUI.launch())                              │
│  - All action listeners                                          │
│  - All painting (MapPanel.paintComponent())                    │
│  - Receives updates via SwingUtilities.invokeLater()            │
└─────────────────────────────┬───────────────────────────────────┘
                              │
                              ▼
┌─────────────────────────────────────────────────────────────────┐
│               SUMO Simulation Thread                             │
│  Thread name: "SUMO-Simulation-Thread"                          │
│  Started by: new Thread(liveConnectionSumo).start()             │
│                                                                  │
│  Loop (while running):                                          │
│  1. Simulation.step()                                            │
│  2. trafficControl.applyPerStep(simTime)                        │
│  3. Thread.sleep(sleepMs) - throttles UI update rate           │
│  4. Collect vehicle IDs + positions                              │
│  5. Compute metrics (avgWait, congestion, throughput)          │
│  6. SwingUtilities.invokeLater() → update UI                    │
│  7. Update sound states                                         │
└─────────────────────────────────────────────────────────────────┘
```

## Key Design Patterns

### 1. Singleton Pattern
```java
// SoundManager - one instance for entire app
public class SoundManager {
    private static final SoundManager INSTANCE = new SoundManager();
    public static SoundManager getInstance() { return INSTANCE; }
}

// Logging - static logger
public final class Logging {
    public static final Logger LOG = Logger.getLogger("TrafficSim");
}
```

### 2. Thread-Safe State Sharing
```java
// ConcurrentHashMap for thread-safe vehicle data
private final Map<String, Point2D.Double> vehicles = new ConcurrentHashMap<>();
private final Map<String, String> vehicleTypes = new ConcurrentHashMap<>();
private final Map<String, Double> vehicleSpeeds = new ConcurrentHashMap<>();

// Volatile for simple flags
private volatile boolean started = false;
private volatile boolean running = true;
```

### 3. Reflection for API Compatibility
```java
// Try multiple method signatures for version compatibility
private static Object tryInvokeRet(Class<?> clazz, String methodName, Class<?>[] sig, Object[] args) {
    try {
        Method m = clazz.getMethod(methodName, sig);
        return m.invoke(null, args);
    } catch (Exception ignored) { return null; }
}
```

### 4. Command Queue Pattern
```java
// Roadblock commands queued from UI, processed in simulation thread
public static final BlockingQueue<RoadblockCmd> QUEUE_ROADBLOCK_CMD = 
    new LinkedBlockingQueue<>();

private void processRoadblockQueue() {
    RoadblockCmd cmd;
    while ((cmd = QUEUE_ROADBLOCK_CMD.poll()) != null) {
        // Apply block/unblock to SUMO edge
    }
}
```

## Configuration File Flow

```
Main.SUMOCFG_PATH = "sumo/final.sumocfg"
         │
         ▼
┌─────────────────────┐
│  readNetFileFrom..  │ ───▶ final.net.xml
│  readRouteFilesFrom │ ───▶ final.rou.xml
└─────────┬───────────┘
          │
          ▼
┌─────────────────────────────────────────────────┐
│              MapVisualisation                     │
│  initBoundsFromFiles()                            │
│      │                                           │
│      ├── readConvBoundaryFromNet() → Bounds     │
│      ├── loadRoadGeometriesFromNet() → RoadGeom[]│
│      ├── loadTlsPositionsFromNet() → Map<TLS>   │
│      ├── generateBuildings() → BuildingData[]    │
│      └── generateTrees() → TreeData[]           │
└─────────────────────────────────────────────────┘
          │
          ▼
┌─────────────────────────────────────────────────┐
│              VehicleInjection                    │
│  loadTripRoutesFromRou()                         │
│      │                                           │
│      └── parseTrips() → TRIP_ROUTES (Map)       │
└─────────────────────────────────────────────────┘
```

## Memory & Performance Considerations

### Concurrent Collections
- `ConcurrentHashMap` for vehicle/TLS state (avoids ConcurrentModificationException)
- `BlockingQueue` for command queues (thread-safe producer-consumer)
- `Collections.synchronizedList()` for route lists

### Caching Strategy
- Route variants cached: `variantsByScenarioType` (key: baseId|typeId)
- Road geometry loaded once: `ROAD_GEOMS` (static volatile)
- TLS positions loaded once: `TLS_POSITIONS` (static volatile)

### GUI Optimization
- Swing double-buffering (default)
- `repaint()` called only when data changes
- Batch UI updates via `SwingUtilities.invokeLater()`
- `Thread.sleep(sleepMs)` throttles update rate (configurable 1-100ms)
