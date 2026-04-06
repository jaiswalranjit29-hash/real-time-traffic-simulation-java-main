# API Documentation

## Main Class

**Package:** `org.example`  
**File:** `src/main/java/org/example/Main.java`

### Constants

| Constant | Type | Description |
|----------|------|-------------|
| `TYPE_CAR` | `String` | `"car"` - Passenger vehicle type |
| `TYPE_TRUCK` | `String` | `"truck"` - Truck/lorry vehicle type |
| `TYPE_BUS` | `String` | `"bus"` - Bus vehicle type |
| `TYPE_AMBULANCE` | `String` | `"ambulance"` - Emergency vehicle type |
| `SUMOCFG_PATH` | `String` | `"sumo/final.sumocfg"` - Path to SUMO config |
| `DROP_SECOND_ROUTE` | `boolean` | `false` - Feature flag (not used) |
| `THROUGHPUT_WINDOW_SEC` | `double` | `300.0` - Throughput calculation window (5 min) |

### Methods

```java
public static void main(String[] args)
```
Application entry point. Validates SUMO config, loads data, launches GUI.

---

## GUI Class

**Package:** `org.example`  
**File:** `src/main/java/org/example/GUI.java`

### Constants

| Constant | Type | Description |
|----------|------|-------------|
| `FILTER` | `VehicleFilter` | Global vehicle filter instance |

### Nested Class: VehicleFilter

Implements `MapVisualisation.Filter`. Controls which vehicles are visible.

```java
public static class VehicleFilter implements MapVisualisation.Filter {
    public volatile boolean showCars = true;
    public volatile boolean showTrucks = true;
    public volatile boolean showBuses = true;
    public volatile double minSpeedMps = 0.0;  // Minimum speed filter (m/s)
}
```

**Filter Implementation:**
```java
public boolean allows(String type, double speedMps) {
    return allowsType(type) && speedMps >= minSpeedMps;
}
```

### Methods

```java
public static void launch()
```
Builds and displays the main application window (1320x750, dark theme).

---

## LiveConnectionSumo Class

**Package:** `org.example`  
**File:** `src/main/java/org/example/LiveConnectionSumo.java`

### Constructor

```java
public LiveConnectionSumo(
    JFrame owner,
    MapVisualisation.MapPanel mapPanel,
    MapVisualisation.TrendChartPanel trendChart,
    GUI.VehicleFilter filter,
    JLabel activeVehiclesLabel,
    JLabel visibleVehiclesLabel,
    JLabel byTypeLabel,
    JLabel avgWaitLabel,
    JLabel congestionLabel,
    JLabel throughputLabel,
    JLabel meanSpeedLabel,
    JLabel tlStateLabel,
    JComboBox<VehicleInjection.RouteDef> routeCombo,
    JComboBox<TrafficControl.TlsItem> tlCombo,
    TrafficControl trafficControl,
    Runnable onStopped
)
```

### Methods

```java
public void startSimulation()
```
Enables simulation stepping. Call after SUMO is loaded.

```java
public void stopSimulation()
```
Stops the simulation loop gracefully.

```java
public void setSpeedDelay(int ms, int speedFactorUi)
```
Sets simulation step delay. Higher delay = slower simulation.

**Parameters:**
- `ms`: Sleep time between steps (1-100ms)
- `speedFactorUi`: UI speed multiplier (1-10x)

```java
public void exportMetricsCsv(Component parent, String selectedRouteName, BufferedImage chartImg)
```
Opens save dialog and exports metrics to CSV file.

**Parameters:**
- `parent`: Parent component for dialog
- `selectedRouteName`: Route name for CSV header
- `chartImg`: Optional chart PNG to save alongside CSV

```java
public void exportSummaryPdf(JFrame parent, String selectedRouteName, BufferedImage chartImage)
```
Opens save dialog and exports summary to PDF file.

**Parameters:**
- `parent`: Parent JFrame for dialog
- `selectedRouteName`: Route name for report
- `chartImage`: Chart image to embed in PDF

### Nested Class: MetricRow

Immutable data class storing one metrics sample.

```java
public static class MetricRow {
    final String exportLocalTime;      // Export timestamp
    final double simTime;              // Simulation time (seconds)
    final int activeVehicles;          // Total active vehicles
    final int stoppedVehicles;        // Stopped (speed < 0.1 m/s)
    final double congestionIndex;      // stopped/active ratio
    final double avgWaitSeconds;       // Average waiting time
    final double meanSpeedMps;         // Mean speed (m/s)
    final double throughputVph;        // Vehicles per hour
    final int speedFactorUi;           // UI speed multiplier
    final int visibleVehicles;        // Vehicles matching filter
    final int visibleCars;
    final int visibleTrucks;
    final int visibleBuses;
    final boolean ruleBasedEnabled;   // Rule-based TLS state
}
```

### Nested Class: RoadblockCmd

```java
public static class RoadblockCmd {
    public final String edgeId;   // Edge to block/unblock
    public final boolean block;   // true=block, false=unblock
}
```

### Static Fields

```java
public static final BlockingQueue<RoadblockCmd> QUEUE_ROADBLOCK_CMD
```
Command queue for roadblock operations. Add commands from UI thread, processed by simulation thread.

---

## VehicleInjection Class

**Package:** `org.example`  
**File:** `src/main/java/org/example/VehicleInjection.java`

### Static Fields

```java
public static final LinkedHashMap<String, RouteDef> TRIP_ROUTES
```
All parsed trip definitions from .rou.xml. Key = from-edge ID.

```java
public static final List<RouteDef> ALLOWED_ROUTES
```
Routes that are valid (SUMO can route between from/to edges).

### Nested Class: RouteDef

```java
public static class RouteDef {
    public final String baseId;      // Unique route ID prefix
    public String name;              // Display name (e.g., "Route 1")
    public final String fromEdge;    // Origin edge ID
    public final String toEdge;      // Destination edge ID
    public final List<String> viaEdges;  // Intermediate edges
}
```

### Methods

```java
public static void loadTripRoutesFromRou()
```
Parses .rou.xml files specified in sumocfg. Loads trips into `TRIP_ROUTES`. Called during app init.

```java
public static void rebuildAllowedRoutesAndDropdown(JComboBox<RouteDef> routeCombo)
```
Called after SUMO starts. Validates routes, builds dropdown, generates long variants.

```java
public static void injectVehicles(JFrame owner, String typeId, RouteDef rd, int n)
```
Injects vehicles into simulation.

**Parameters:**
- `owner`: Parent frame for dialogs
- `typeId`: Vehicle type (`Main.TYPE_CAR`, `TYPE_TRUCK`, etc.)
- `rd`: Selected route definition
- `n`: Number of vehicles to spawn

---

## TrafficControl Class

**Package:** `org.example`  
**File:** `src/main/java/org/example/TrafficControl.java`

### Nested Class: TlsItem

```java
public static class TlsItem {
    public final String id;    // SUMO TLS ID
    public final String tag;   // Human-friendly label (e.g., "t1")
}
```

### Nested Class: ManualTlsMode

```java
public enum ManualTlsMode {
    NONE,        // No manual override
    FORCE_RED,   // Forced to red
    FORCE_GREEN  // Forced to green
}
```

### Constructor

```java
public TrafficControl(JComboBox<TlsItem> tlComboRef, JLabel tlStateLabel)
```

### Methods

```java
public boolean isRuleBasedTlsEnabled()
```
Returns rule-based TLS state.

```java
public void setSelectedTls(String tlsId)
```
Sets currently selected TLS for manual control.

```java
public void setRuleBasedTlsEnabled(boolean enabled)
```
Enables/disables rule-based TLS. When disabled, restores all TLS to original programs.

```java
public void applyPerStep(double simTime)
```
Called every simulation step. Applies rule-based logic first, then manual overrides.

```java
public void forceTrafficLightRed(String tlsId)
```
Forces TLS to red. State persists until reset.

```java
public void forceTrafficLightGreen(String tlsId)
```
Forces TLS to green. State persists until reset.

```java
public void resetAllForcedTrafficLights()
```
Resets all manually forced TLS to their original programs.

```java
public String buildTlsStatusString()
```
Returns HTML string for TLS status label. Format:
```
<html>TL: t1<br>ryGr | AUTO | RULE=ON</html>
```

---

## MapVisualisation Class

**Package:** `org.example`  
**File:** `src/main/java/org/example/MapVisualisation.java`

### Nested Interface: Filter

```java
public interface Filter {
    boolean allows(String type, double speedMps);
}
```

### Nested Class: Bounds

```java
public static class Bounds {
    final double minX, minY, maxX, maxY;

    boolean sane();  // Returns true if bounds are valid
}
```

### Nested Class: RoadGeom

```java
public static class RoadGeom {
    final String edgeId;       // Edge/lane ID
    final int laneIndex;       // Lane index (0 = rightmost)
    final boolean internal;    // True for internal junction edges
    final float laneWidth;     // Width in meters
    final double[] xy;         // Shape coordinates [x1,y1,x2,y2,...]
}
```

### Static Fields (Visual Effects)

```java
public static volatile boolean IS_NIGHT_MODE = false;
public static volatile boolean IS_RAIN_MODE = false;
public static volatile boolean SHOW_HEATMAP = false;
```

### Static Fields (Roadblocks)

```java
public static final Set<String> ACTIVE_ROADBLOCKS
```
Set of edge IDs currently blocked. Thread-safe via ConcurrentHashMap.newKeySet().

### Static Methods

```java
public static Bounds getActiveBounds()
```
Returns current map bounds (parsed from net.xml or fallback).

```java
public static List<RoadGeom> getRoadGeoms()
```
Returns cached road geometry list.

```java
public static Map<String, Point2D.Double> getTlsPositions()
```
Returns TLS ID to position map.

```java
public static Map<String, String> getTlsLabels()
```
Returns TLS ID to short label (t1, t2, t3...) map.

```java
public static void initBoundsFromFiles()
```
Initializes bounds, road geometry, TLS positions from net.xml. Called at startup.

```java
public static BufferedImage renderComponentToImage(JComponent comp, int fallbackW, int fallbackH)
```
Renders any Swing component to BufferedImage for export.

### Nested Class: MapPanel

Extends `JPanel`. Interactive map display with zoom/pan/rotate.

**Constructor:**
```java
public MapPanel(Filter filter)
```

**Methods:**
```java
public void updateVehicles(
    Map<String, Point2D.Double> newPos,
    Map<String, String> newTypes,
    Map<String, Double> newSpeeds
)
```
Thread-safe vehicle data update. Triggers repaint.

```java
public void updateTlsStates(Map<String, String> newStates)
```
Updates TLS states for rendering.

```java
public void setRoadblockMode(boolean enabled)
public boolean isRoadblockMode()
```
Roadblock toggle mode.

```java
public void clearSelection()
```
Clears vehicle selection/tracking.

```java
public String getTrackedVehicleId()
```
Returns currently tracked vehicle ID (or null).

### Nested Class: TrendChartPanel

Extends `JPanel`. Displays live line charts for metrics.

**Constructor:**
```java
public TrendChartPanel(int maxPoints)
```
- `maxPoints`: Maximum data points to display (default 120)

**Methods:**
```java
public void addSample(double avgWait, double throughputVph, double congestionIndex)
```
Adds new data point. Thread-safe via synchronized block.

---

## SoundManager Class

**Package:** `org.example`  
**File:** `src/main/java/org/example/SoundManager.java`

### Singleton Access

```java
public static SoundManager getInstance()
```

### Methods

```java
public void playOneShot(String name)
```
Plays a sound effect once (e.g., `"t1_click.mp3"`).

```java
public void setLoopActive(String name, boolean active)
```
Starts/stops a looping sound (e.g., `"rain_loop.mp3"`, `"siren_loop.mp3"`).

```java
public void setMuted(boolean muted)
```
Mutes/unmutes all audio.

```java
public boolean isMuted()
```
Returns current mute state.

```java
public void setVolume(float volume)
```
Sets manual volume (0.0 to 1.0).

```java
public void updateAmbientVolumeByVehicleCount(int activeVehicleCount)
```
Auto-scales volume based on vehicle count. 0 vehicles = 0%, 50+ vehicles = 100%.

---

## Logging Class

**Package:** `org.example`  
**File:** `src/main/java/org/example/Logging.java`

### Static Field

```java
public static final Logger LOG
```
Global logger instance. Use throughout application.

### Static Methods

```java
public static String nowTag()
```
Returns current timestamp string: `"yyyy-MM-dd HH:mm:ss"`.

### Log Levels

| Level | Console | File |
|-------|---------|------|
| `SEVERE` | ✓ | ✓ |
| `WARNING` | ✓ | ✓ |
| `INFO` | ✓ | ✓ |
| `CONFIG` | ✗ | ✓ |
| `FINE` | ✗ | ✓ |
| `FINER` | ✗ | ✓ |
| `FINEST` | ✗ | ✓ |

### Log File

Location: `traffic_sim.log` (in working directory)  
Rotation: 1MB per file, 3 files kept.

---

## Package: `org.example`

All classes are in the default package `org.example`.

### Class Summary

| Class | Type | Purpose |
|-------|------|---------|
| `Main` | Final class | Entry point |
| `GUI` | Final class | UI construction |
| `LiveConnectionSumo` | Class | SUMO connection & simulation loop |
| `VehicleInjection` | Final class | Route loading & vehicle spawning |
| `TrafficControl` | Class | Traffic light control logic |
| `MapVisualisation` | Final class | Map rendering & visualization |
| `SoundManager` | Final class | Audio management |
| `Logging` | Final class | Logging utility |

---

## Usage Examples

### Adding a Vehicle Filter

```java
// Hide trucks from view
GUI.FILTER.showTrucks = false;

// Set minimum speed filter (only show vehicles moving > 5 m/s)
GUI.FILTER.minSpeedMps = 5.0;
```

### Controlling Traffic Lights

```java
// In your code, get reference to TrafficControl
TrafficControl tc = new TrafficControl(tlCombo, tlStateLabel);

// Force a light red
tc.forceTrafficLightRed("t1");

// Enable rule-based control
tc.setRuleBasedTlsEnabled(true);

// Reset all forced lights
tc.resetAllForcedTrafficLights();
```

### Exporting Data

```java
// Get chart image
BufferedImage chartImg = MapVisualisation.renderComponentToImage(trendChart, 900, 320);

// Export to CSV
liveConnectionSumo.exportMetricsCsv(frame, "Route 1", chartImg);

// Export to PDF
liveConnectionSumo.exportSummaryPdf(frame, "Route 1", chartImg);
```

### Roadblock Commands

```java
// From UI thread - add command to queue
LiveConnectionSumo.QUEUE_ROADBLOCK_CMD.add(
    new LiveConnectionSumo.RoadblockCmd("edge_id", true)  // block
);

// Unblock
LiveConnectionSumo.QUEUE_ROADBLOCK_CMD.add(
    new LiveConnectionSumo.RoadblockCmd("edge_id", false)  // unblock
);
```

### Accessing Metrics

```java
// Get all stored metrics
List<MetricRow> metrics;
synchronized (metricsLog) {
    metrics = new ArrayList<>(metricsLog);
}

// Access fields
for (MetricRow row : metrics) {
    System.out.println("Time: " + row.simTime);
    System.out.println("Vehicles: " + row.activeVehicles);
    System.out.println("Congestion: " + row.congestionIndex);
}
```

---

## Thread Safety

### Thread-Safe

- `ConcurrentHashMap` based collections in `MapPanel`
- `BlockingQueue` for command queues
- `volatile` flags for simple booleans
- `Collections.synchronizedList()` for metrics log

### Not Thread-Safe

- Most Swing components (access only from EDT)
- Static `ROAD_GEOMS`, `TLS_POSITIONS` caches (read-only after init)

### EDT (Event Dispatch Thread) Access

All Swing component access must be on EDT. The simulation thread uses `SwingUtilities.invokeLater()` for UI updates.

---

## SUMO TraCI API (via libtraci)

### Vehicle Class

```java
Vehicle.getIDList()                    // List<String> - all vehicle IDs
Vehicle.getPosition(String vehId)      // TraCIPosition - x,y coordinates
Vehicle.getSpeed(String vehId)         // double - speed in m/s
Vehicle.add(String id, String routeId, String typeId)  // Add vehicle
```

### Simulation Class

```java
Simulation.preloadLibraries()          // Load native SUMO libs
Simulation.start(StringVector cmd)     // Start SUMO with args
Simulation.step()                      // Advance one step
Simulation.getCurrentTime()           // double - simulation time in seconds
Simulation.close()                     // Shutdown SUMO
```

### TrafficLight Class

```java
TrafficLight.getIDList()              // List all TLS IDs
TrafficLight.getRedYellowGreenState(String tlsId)  // String - current state
TrafficLight.setRedYellowGreenState(String tlsId, String state)  // Set state
TrafficLight.getProgram(String tlsId) // Get current program ID
TrafficLight.setProgram(String tlsId, String programId)  // Set program
```

### Route Class

```java
Route.add(String routeId, StringVector edges)  // Add route to SUMO
```

### Edge Class

```java
Edge.setDisallowed(String edgeId, StringVector classes)  // Set disallowed vehicle classes
```

### Lane Class

```java
Lane.getLength(String laneId)         // double - lane length in meters
Lane.getAllowed(String laneId)        // StringVector - allowed vehicle classes
```
