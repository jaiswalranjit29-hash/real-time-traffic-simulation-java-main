// ===================== MapVisualisation.java =====================
package org.example;

// Import files: Swing GUI core package, used to build map panel, event listeners, and graphics drawing.
import javax.swing.*;
// Import files: XML parsing core packages, used to parse SUMO .net.xml road network configuration.
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;

// Import files: AWT graphics core package, used for 2D rendering, coordinate transforms, and mouse handling.
import java.awt.*;
import java.awt.event.*;
import java.awt.geom.Path2D;
import java.awt.geom.Point2D;
import java.awt.image.BufferedImage;
// Import files: File IO package, used to read .net.xml/.sumocfg config files.
import java.io.File;
// Import files: Java collections, used to store network geometry, TLS positions, and vehicle data
// (thread-safe collections are important here).
import java.util.*;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

// Import files: W3C DOM XML parsing package for reading XML nodes and attributes.
import org.w3c.dom.*;

/**
 * Class: MapVisualisation
 * Access modifier: final -> cannot be inherited.
 * Design intent: this is the visualization core; no extension needed; prevents inheritance-related complexity.
 *
 * Purpose: Core map visualization class for SUMO traffic simulation.
 *
 * Responsibilities:
 * 1) Parse SUMO .net.xml network file to extract map bounds, road geometry, and traffic light (TLS) positions.
 * 2) Provide a MapPanel with zoom/pan/rotate interactions and thread-safe vehicle updates.
 * 3) Convert world coordinates (meters) to screen coordinates (pixels), draw roads/TLS/vehicles.
 * 4) Provide a TrendChartPanel that displays avg wait time, throughput, and congestion in real time.
 * 5) Provide helper utilities such as rendering components to images.
 */

/**
 * Module Introduction:
 * (1) Role: Core visualization module for SUMO traffic simulation system.
 * (2) Primary functions:
 *  - Parse SUMO .net.xml to extract map boundaries, roads, and traffic signal locations.
 *  - Control the user interaction panel (zoom/pan/rotate).
 *  - Rely on LiveConnectionSumo for real-time data and integrate with GUI interactions.
 */
public final class MapVisualisation {

    // Private constructor: prevent instantiation (utility class design).
    private MapVisualisation() {}

    // ===================== Core interface definitions (Interfaces) =====================
    // Filter contract (GUI filter will implement this)
    /**
     * Interface: Filter
     * Purpose: Defines a contract for vehicle filtering rules (supports Open/Closed principle).
     * Scenario: GUI checkbox selection (show cars/trucks/buses) uses this interface to decide what to draw.
     * Typical usage: GUI provides an implementation and passes it into MapPanel.
     */
    /*
     * Filter Interface: Control vehicle visibility by type and speed.
     */
    public interface Filter {
        /**
         * Filter method: decide whether a vehicle of given type/speed is allowed to be drawn.
         * @param type vehicle type (Main.TYPE_CAR/TYPE_TRUCK/TYPE_BUS)
         * @param speedMps vehicle speed (m/s)
         * @return true = draw, false = skip
         */
        boolean allows(String type, double speedMps);
    }

    // ===================== Internal data model (static inner classes) =====================
    /**
     * Static inner class: Bounds
     * Purpose: Stores map bounds (min/max X/Y) and provides a sanity check.
     * Design: Immutable (final fields) -> thread-safe and safe from mutation.
     */
    /*
     * Bounds: stores map boundaries and can check whether they are valid.
     */
    public static class Bounds {
        final double minX, minY, maxX, maxY; // Map boundary coordinates in world coordinates (meters)
        Bounds(double minX, double minY, double maxX, double maxY) {
            this.minX = minX; this.minY = minY; this.maxX = maxX; this.maxY = maxY;
        }
        // Check whether bounds are valid (max > min)
        boolean sane() { return maxX > minX && maxY > minY; }
    }

    /**
     * Static inner class: RoadGeom
     * Purpose: Encapsulates a single lane geometry; cache it to avoid re-parsing XML repeatedly.
     * Fields:
     * - edgeId: road edge ID
     * - laneIndex: lane index
     * - internal: whether internal edge (junction connector)
     * - laneWidth: lane width (meters)
     * - xy: lane shape coordinates (x1,y1,x2,y2,...)
     *
     * Key flow:
     * initBoundsFromFiles() -> readConvBoundaryFromNet() -> loadRoadGeometriesFromNet() -> loadTlsPositionsFromNet()
     */
    /*
     * RoadGeom: stores road info including road ID, lane index, width, and coordinates.
     */
    public static class RoadGeom {
        final String edgeId;
        final int laneIndex;
        final boolean internal;
        final float laneWidth;
        final double[] xy;
        RoadGeom(String edgeId, int laneIndex, boolean internal, float laneWidth, double[] xy) {
            this.edgeId = edgeId;
            this.laneIndex = laneIndex;
            this.internal = internal;
            this.laneWidth = laneWidth;
            this.xy = xy;
        }
    }

    // ===================== Global static caches (thread-safety) =====================
    // Map bounds cache (volatile ensures visibility across threads).
    private static volatile Bounds NET_BOUNDS = null;
    // Fallback bounds used if no valid bounds can be parsed.
    private static volatile Bounds FALLBACK_BOUNDS = new Bounds(-100, -100, 100, 100);

    // Drawing flags: internal edges / all lanes / internal connectors
    private static final boolean DRAW_INTERNAL_EDGES = true;
    private static final boolean DRAW_ALL_LANES = true;
    private static final boolean DRAW_INTERNAL_CONNECTORS = DRAW_INTERNAL_EDGES;

    // Road drawing style constants: thickness multiplier, minimum pixel width, lane markings
    private static final double ROAD_THICKNESS_MULT = 1.25;
    private static final double ROAD_MIN_PX = 6.0;
    private static final boolean DRAW_LANE_MARKINGS = true;

    // Visual effect flags (controlled from GUI)
    public static volatile boolean IS_NIGHT_MODE = false;
    public static volatile boolean IS_RAIN_MODE = false;
    public static volatile boolean SHOW_HEATMAP = false;

    // Roadblock storage: set of edge IDs that are currently blocked.
    public static final java.util.Set<String> ACTIVE_ROADBLOCKS = java.util.concurrent.ConcurrentHashMap.newKeySet();

    // Global cache: road geometries (volatile for cross-thread visibility).
    private static volatile java.util.List<RoadGeom> ROAD_GEOMS = java.util.Collections.emptyList();
    // Global cache: TLS positions (key=TLS ID, value=world coordinates).
    private static volatile Map<String, Point2D.Double> TLS_POSITIONS = java.util.Collections.emptyMap();
    // Global cache: TLS labels (key=TLS ID, value=simplified label like t1/t2).
    private static volatile Map<String, String> TLS_LABELS = java.util.Collections.emptyMap();

    // ===================== Building data =====================
    public static class BuildingData {
        final double wx, wy;       // world position center
        final double width, depth; // meters
        final int floors;          // 1-5
        final Color wallColor, roofColor, sideColor;
        final long seed;           // for window pattern
        BuildingData(double wx, double wy, double width, double depth, int floors,
                     Color wallColor, Color roofColor, Color sideColor, long seed) {
            this.wx = wx; this.wy = wy;
            this.width = width; this.depth = depth;
            this.floors = floors;
            this.wallColor = wallColor; this.roofColor = roofColor; this.sideColor = sideColor;
            this.seed = seed;
        }
    }
    private static volatile List<BuildingData> BUILDINGS = java.util.Collections.emptyList();

    // ===================== Tree data =====================
    public static class TreeData {
        final double wx, wy;
        final int size; // 1-3
        TreeData(double wx, double wy, int size) { this.wx = wx; this.wy = wy; this.size = size; }
    }
    private static volatile List<TreeData> TREES = java.util.Collections.emptyList();

    // ===================== Public getters =====================
    // Get active bounds (prefer parsed bounds; otherwise fallback).
    public static Bounds getActiveBounds() {
        Bounds b = NET_BOUNDS;
        return (b != null && b.sane()) ? b : FALLBACK_BOUNDS;
    }

    // Get road geometry list (visibility guaranteed by volatile).
    public static List<RoadGeom> getRoadGeoms() { return ROAD_GEOMS; }

    // Get TLS positions.
    public static Map<String, Point2D.Double> getTlsPositions() { return TLS_POSITIONS; }

    // Get TLS labels.
    public static Map<String, String> getTlsLabels() { return TLS_LABELS; }

    // ===================== Core initialization =====================
    /**
     * Initialize map bounds and geometry data.
     * Flow:
     * 1) Read net.xml path from sumocfg.
     * 2) Parse net.xml convBoundary to get bounds.
     * 3) Load road geometries and TLS positions, build simplified TLS labels.
     *
     * Error handling: catch all exceptions, log them, and keep fallback bounds to avoid crashing.
     */
    /*
     * English: Entry method for map data initialization; parses SUMO configuration files and coordinates
     * the loading of boundary, road, and traffic light data.
     */
    public static void initBoundsFromFiles() {
        try {
            // Step 1: read net.xml path from sumocfg config file
            String netPath = readNetFileFromSumocfg(Main.SUMOCFG_PATH);
            if (netPath == null || netPath.isBlank()) netPath = "final.net.xml";
            File netFile = resolveRelativeToSumocfg(netPath);

            // Step 2: parse convBoundary from net.xml to get map bounds
            Bounds b = readConvBoundaryFromNet(netFile);
            if (b != null && b.sane()) {
                // Add 3% padding so elements are not drawn right at the border.
                NET_BOUNDS = addPadding(b, 0.03);
                Logging.LOG.info("Map bounds loaded: " + netFile.getPath());

                // Step 3: load road geometry, TLS positions, and TLS labels
                ROAD_GEOMS = loadRoadGeometriesFromNet(netFile);
                TLS_POSITIONS = loadTlsPositionsFromNet(netFile);
                TLS_LABELS = buildTlsLabels(TLS_POSITIONS.keySet());
                // Step 4: generate buildings and trees along roads
                BUILDINGS = generateBuildings(NET_BOUNDS, ROAD_GEOMS);
                TREES = generateTrees(NET_BOUNDS, ROAD_GEOMS);
                Logging.LOG.info("Generated " + BUILDINGS.size() + " buildings and " + TREES.size() + " trees.");
            } else {
                Logging.LOG.warning("convBoundary not found; using fallback bounds.");
            }
        } catch (Exception e) {
            // Catch all exceptions; log with stack trace; fallback remains active.
            Logging.LOG.log(java.util.logging.Level.WARNING, "Bounds init failed; using fallback.", e);
        }
    }

    // Add padding around bounds to avoid drawing right on the edge.
    private static Bounds addPadding(Bounds b, double frac) {
        double dx = (b.maxX - b.minX) * frac;
        double dy = (b.maxY - b.minY) * frac;
        return new Bounds(b.minX - dx, b.minY - dy, b.maxX + dx, b.maxY + dy);
    }

    /**
     * Parse net.xml "location" node and extract convBoundary.
     * XML security hardening: disable external DTD loading and entity expansion.
     */
    /*
     * Extracts map boundary coordinates from .net.xml and checks validity.
     */
    private static Bounds readConvBoundaryFromNet(File netFile) {
        try {
            if (netFile == null || !netFile.exists()) return null;

            // XML parser factory configuration (security hardening)
            DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
            dbf.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
            dbf.setExpandEntityReferences(false);
            DocumentBuilder db = dbf.newDocumentBuilder();
            Document doc = db.parse(netFile);
            doc.getDocumentElement().normalize();

            // Read convBoundary attribute from the "location" node
            NodeList locs = doc.getElementsByTagName("location");
            if (locs.getLength() == 0) return null;

            Element loc = (Element) locs.item(0);
            String cb = loc.getAttribute("convBoundary");
            if (cb == null || cb.isBlank()) return null;

            // Parse coordinate string (minX,minY,maxX,maxY)
            String[] p = cb.split(",");
            if (p.length != 4) return null;

            double minX = Double.parseDouble(p[0].trim());
            double minY = Double.parseDouble(p[1].trim());
            double maxX = Double.parseDouble(p[2].trim());
            double maxY = Double.parseDouble(p[3].trim());
            return new Bounds(minX, minY, maxX, maxY);
        } catch (Exception ex) {
            // If XML parsing fails, log and return null
            Logging.LOG.log(java.util.logging.Level.WARNING, "Failed reading convBoundary from net.xml", ex);
            return null;
        }
    }

    /**
     * Parse .net.xml file to extract lane geometry (shapes).
     * SUMO provides coordinates, but drawing needs conversion from
     * World Coordinates (meters) to Screen Coordinates (pixels).
     */
    /*
     * Extract lane information (ID, width, coordinates) from .net.xml and store it into RoadGeom objects
     * to avoid repeated parsing.
     */
    private static java.util.List<RoadGeom> loadRoadGeometriesFromNet(File netFile) {
        java.util.List<RoadGeom> out = new java.util.ArrayList<>();
        try {
            if (netFile == null || !netFile.exists()) return out;

            // XML parsing security configuration
            DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
            dbf.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
            dbf.setExpandEntityReferences(false);

            DocumentBuilder db = dbf.newDocumentBuilder();
            Document doc = db.parse(netFile);
            doc.getDocumentElement().normalize();

            // Iterate all "edge" nodes
            NodeList edges = doc.getElementsByTagName("edge");
            for (int i = 0; i < edges.getLength(); i++) {
                Node n = edges.item(i);
                if (!(n instanceof Element)) continue;
                Element edge = (Element) n;

                String id = edge.getAttribute("id");
                String fn = edge.getAttribute("function");
                boolean internal = (id != null && id.startsWith(":")) || "internal".equalsIgnoreCase(fn);
                if (internal && !DRAW_INTERNAL_EDGES) continue;

                // Iterate all "lane" nodes under the edge
                NodeList lanes = edge.getElementsByTagName("lane");
                for (int j = 0; j < lanes.getLength(); j++) {
                    Node ln = lanes.item(j);
                    if (!(ln instanceof Element)) continue;
                    Element lane = (Element) ln;

                    // If DRAW_ALL_LANES is false, only draw lane index 0
                    if (!DRAW_ALL_LANES) {
                        String idxStr = lane.getAttribute("index");
                        if (idxStr != null && !idxStr.isBlank() && !"0".equals(idxStr.trim())) continue;
                    }

                    // Read lane shape coordinate string
                    String shape = lane.getAttribute("shape");
                    if (shape == null || shape.isBlank()) continue;

                    // Read lane width (default 3.2m)
                    float w = 3.2f;
                    try {
                        String wStr = lane.getAttribute("width");
                        if (wStr != null && !wStr.isBlank()) w = Float.parseFloat(wStr.trim());
                    } catch (Exception ignore) {
                        // Ignore parsing errors and keep default width
                    }

                    // Parse shape to double array
                    double[] xy = parseShape(shape);

                    // Read lane index (default 0)
                    int laneIndex = 0;
                    try {
                        String idxStr2 = lane.getAttribute("index");
                        if (idxStr2 != null && !idxStr2.isBlank()) laneIndex = Integer.parseInt(idxStr2.trim());
                    } catch (Exception ignore) {
                        // Ignore parsing errors and keep default index
                    }

                    // Require at least 2 points (4 numbers)
                    if (xy.length >= 4) out.add(new RoadGeom(id, laneIndex, internal, w, xy));
                }
            }

            Logging.LOG.info("Road geometry loaded: " + out.size() + " lane-shapes from " + netFile.getPath());
        } catch (Exception e) {
            // Continue without roads if parsing fails.
            Logging.LOG.log(java.util.logging.Level.WARNING, "Road geometry load failed; continuing without roads.", e);
        }

        // Storing RoadGeom allows efficient repainting in paintComponent without re-parsing.
        return out;
    }

    /**
     * Load traffic light (TLS) positions from net.xml.
     * Logic:
     * 1) Read junction coordinates.
     * 2) Build edge -> to-junction mapping.
     * 3) Associate TLS IDs to junctions via connection/tlLogic nodes.
     * 4) Map TLS ID to junction position.
     */
    /*
     * Obtain traffic light positions and map them to corresponding junction coordinates for map display.
     */
    private static Map<String, Point2D.Double> loadTlsPositionsFromNet(File netFile) {
        try {
            DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
            dbf.setNamespaceAware(false);
            dbf.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
            DocumentBuilder db = dbf.newDocumentBuilder();
            Document doc = db.parse(netFile);
            doc.getDocumentElement().normalize();

            // Step 1: read all junction coordinates
            Map<String, Point2D.Double> junctionPos = new HashMap<>();
            NodeList junctions = doc.getElementsByTagName("junction");
            for (int i = 0; i < junctions.getLength(); i++) {
                Node n = junctions.item(i);
                if (!(n instanceof Element)) continue;
                Element j = (Element) n;
                String id = j.getAttribute("id");
                String xs = j.getAttribute("x");
                String ys = j.getAttribute("y");
                if (id == null || id.isBlank() || xs == null || ys == null) continue;
                try {
                    double x = Double.parseDouble(xs.trim());
                    double y = Double.parseDouble(ys.trim());
                    junctionPos.put(id.trim(), new Point2D.Double(x, y));
                } catch (Exception ignore) {
                    // Skip invalid coordinates
                }
            }

            // Step 2: build edge -> "to junction" mapping
            Map<String, String> edgeToNode = new HashMap<>();
            NodeList edges = doc.getElementsByTagName("edge");
            for (int i = 0; i < edges.getLength(); i++) {
                Node n = edges.item(i);
                if (!(n instanceof Element)) continue;
                Element e = (Element) n;
                String id = e.getAttribute("id");
                if (id == null || id.isBlank()) continue;

                // Skip internal edges
                if (id.startsWith(":")) continue;
                String func = e.getAttribute("function");
                if (func != null && func.equalsIgnoreCase("internal")) continue;

                String to = e.getAttribute("to");
                if (to != null && !to.isBlank()) edgeToNode.put(id.trim(), to.trim());
            }

            // Step 3: associate TLS -> junction via connection nodes
            Map<String, String> tlsToJunction = new LinkedHashMap<>();
            NodeList conns = doc.getElementsByTagName("connection");
            for (int i = 0; i < conns.getLength(); i++) {
                Node n = conns.item(i);
                if (!(n instanceof Element)) continue;
                Element c = (Element) n;
                String tl = c.getAttribute("tl");
                if (tl == null || tl.isBlank()) continue;
                tl = tl.trim();

                String fromEdge = c.getAttribute("from");
                if (fromEdge != null && !fromEdge.isBlank()) {
                    String jId = edgeToNode.get(fromEdge.trim());
                    if (jId != null && !jId.isBlank() && !tlsToJunction.containsKey(tl)) {
                        tlsToJunction.put(tl, jId);
                    }
                }
            }

            // Step 4: also include tlLogic IDs (in case connection mapping is incomplete)
            NodeList tlLogics = doc.getElementsByTagName("tlLogic");
            for (int i = 0; i < tlLogics.getLength(); i++) {
                Node n = tlLogics.item(i);
                if (!(n instanceof Element)) continue;
                Element tl = (Element) n;
                String id = tl.getAttribute("id");
                if (id != null && !id.isBlank() && !tlsToJunction.containsKey(id.trim())) {
                    tlsToJunction.put(id.trim(), id.trim());
                }
            }

            // Step 5: map TLS IDs to coordinates
            Map<String, Point2D.Double> out = new LinkedHashMap<>();
            for (Map.Entry<String, String> e : tlsToJunction.entrySet()) {
                String tlsId = e.getKey();
                String jId = e.getValue();
                Point2D.Double p = junctionPos.get(jId);
                if (p == null) p = junctionPos.get(tlsId);
                if (p != null) out.put(tlsId, p);
            }

            return out;
        } catch (Exception ex) {
            // On parsing errors, log and return empty map.
            Logging.LOG.log(java.util.logging.Level.WARNING,
                    "Failed to load TLS positions from net.xml: " + netFile.getPath(), ex);
            return java.util.Collections.emptyMap();
        }
    }

    // Build simplified TLS labels (t1/t2/t3...) to improve UI readability.
    private static Map<String, String> buildTlsLabels(Iterable<String> tlsIds) {
        ArrayList<String> ids = new ArrayList<>();
        for (String id : tlsIds) if (id != null && !id.isBlank()) ids.add(id.trim());
        ids.sort(String::compareTo); // Sort IDs so labels remain stable
        Map<String, String> out = new HashMap<>();
        for (int i = 0; i < ids.size(); i++) out.put(ids.get(i), "t" + (i + 1));
        return out;
    }

    // ===================== Building generation =====================
    private static List<BuildingData> generateBuildings(Bounds b, List<RoadGeom> roads) {
        List<BuildingData> out = new ArrayList<>();
        if (b == null || roads == null || roads.isEmpty()) return out;
        Random rng = new Random(12345);

        Color[] wallColors = {
                new Color(0x2D3748), new Color(0x374151), new Color(0x3F3F46),
                new Color(0x44403C), new Color(0x3B3226), new Color(0x292524),
                new Color(0x1E3A5F), new Color(0x3D2B1F), new Color(0x4A3728),
                new Color(0x2C3E50), new Color(0x34495E), new Color(0x2E2E3A)
        };

        Set<Long> occupied = new HashSet<>();

        for (RoadGeom rg : roads) {
            if (rg.internal || rg.laneIndex != 0) continue;
            double[] xy = rg.xy;

            for (int k = 0; k < xy.length - 2; k += 2) {
                double x1 = xy[k], y1 = xy[k + 1];
                double x2 = xy[k + 2], y2 = xy[k + 3];
                double dx = x2 - x1, dy = y2 - y1;
                double len = Math.sqrt(dx * dx + dy * dy);
                if (len < 5) continue;

                double nx = -dy / len, ny = dx / len;
                double spacing = 20 + rng.nextDouble() * 18;

                for (double t = spacing / 2; t < len; t += spacing) {
                    double px = x1 + dx * t / len;
                    double py = y1 + dy * t / len;

                    for (int side = -1; side <= 1; side += 2) {
                        if (rng.nextDouble() > 0.55) continue;
                        double offset = 14 + rng.nextDouble() * 22;
                        double bx = px + nx * offset * side + (rng.nextDouble() - 0.5) * 6;
                        double by = py + ny * offset * side + (rng.nextDouble() - 0.5) * 6;

                        long gridKey = ((long) (bx / 12)) * 100000L + (long) (by / 12);
                        if (occupied.contains(gridKey)) continue;
                        occupied.add(gridKey);

                        if (bx < b.minX || bx > b.maxX || by < b.minY || by > b.maxY) continue;

                        double w = 7 + rng.nextDouble() * 16;
                        double d = 7 + rng.nextDouble() * 12;
                        int floors = 1 + rng.nextInt(5);
                        Color wall = wallColors[rng.nextInt(wallColors.length)];
                        Color roof = new Color(
                                Math.min(255, wall.getRed() + 15),
                                Math.min(255, wall.getGreen() + 15),
                                Math.min(255, wall.getBlue() + 15));
                        Color sideC = wall.darker();

                        out.add(new BuildingData(bx, by, w, d, floors, wall, roof, sideC, rng.nextLong()));
                    }
                }
            }
        }
        return out;
    }

    // ===================== Tree generation =====================
    private static List<TreeData> generateTrees(Bounds b, List<RoadGeom> roads) {
        List<TreeData> out = new ArrayList<>();
        if (b == null || roads == null || roads.isEmpty()) return out;
        Random rng = new Random(67890);

        for (RoadGeom rg : roads) {
            if (rg.internal || rg.laneIndex != 0) continue;
            double[] xy = rg.xy;
            for (int k = 0; k < xy.length - 2; k += 2) {
                double x1 = xy[k], y1 = xy[k + 1];
                double x2 = xy[k + 2], y2 = xy[k + 3];
                double dx = x2 - x1, dy = y2 - y1;
                double len = Math.sqrt(dx * dx + dy * dy);
                if (len < 8) continue;
                double nx = -dy / len, ny = dx / len;

                for (double t = 5; t < len; t += 15 + rng.nextDouble() * 20) {
                    double px = x1 + dx * t / len;
                    double py = y1 + dy * t / len;
                    for (int side = -1; side <= 1; side += 2) {
                        if (rng.nextDouble() > 0.35) continue;
                        double offset = 8 + rng.nextDouble() * 10;
                        double tx = px + nx * offset * side + (rng.nextDouble() - 0.5) * 4;
                        double ty = py + ny * offset * side + (rng.nextDouble() - 0.5) * 4;
                        if (tx < b.minX || tx > b.maxX || ty < b.minY || ty > b.maxY) continue;
                        out.add(new TreeData(tx, ty, 1 + rng.nextInt(3)));
                    }
                }
            }
        }
        return out;
    }

    // Parse SUMO shape string (x1,y1 x2,y2 x3,y3...) into a double array.
    private static double[] parseShape(String shape) {
        String[] pts = shape.trim().split("\\s+");
        java.util.List<Double> coords = new java.util.ArrayList<>(pts.length * 2);
        for (String pt : pts) {
            String[] xy = pt.split(",");
            if (xy.length != 2) continue;
            try {
                coords.add(Double.parseDouble(xy[0]));
                coords.add(Double.parseDouble(xy[1]));
            } catch (Exception ignore) {
                // Skip invalid coordinate pair
            }
        }
        double[] arr = new double[coords.size()];
        for (int i = 0; i < coords.size(); i++) arr[i] = coords.get(i);
        return arr;
    }

    // ===================== SUMOCFG parsing =====================
    // Read net-file "value" attribute (network file path) from sumocfg.
    private static String readNetFileFromSumocfg(String sumocfgPath) {
        try {
            File f = new File(sumocfgPath);
            if (!f.exists()) return null;

            DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
            dbf.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
            dbf.setExpandEntityReferences(false);
            DocumentBuilder db = dbf.newDocumentBuilder();
            Document doc = db.parse(f);
            doc.getDocumentElement().normalize();

            NodeList list = doc.getElementsByTagName("net-file");
            if (list.getLength() > 0) {
                Element e = (Element) list.item(0);
                String v = e.getAttribute("value");
                if (v != null && !v.isBlank()) return v.trim();
            }
        } catch (Exception ex) {
            // If parsing fails, log and return null
            Logging.LOG.log(java.util.logging.Level.WARNING, "Failed reading net-file from sumocfg", ex);
        }
        return null;
    }

    // Resolve relative paths: prefer the directory containing sumocfg; otherwise current working directory.
    private static File resolveRelativeToSumocfg(String pathMaybeRelative) {
        File f = new File(pathMaybeRelative);
        if (f.exists()) return f;

        File cfg = new File(Main.SUMOCFG_PATH);
        File baseDir = cfg.getParentFile();
        if (baseDir == null) baseDir = new File(".");
        File alt = new File(baseDir, pathMaybeRelative);
        if (alt.exists()) return alt;

        return f;
    }

    // ===================== Core inner class: MapPanel (interactive map panel) =====================
    /**
     * Static inner class: MapPanel
     * Inheritance: extends JPanel (Swing panel) to use Swing lifecycle and painting system.
     *
     * Features:
     * 1) Zoom, pan, rotate interactions (mouse: left drag pan, right drag rotate, wheel zoom,
     *    double-click or press R to reset).
     * 2) Thread-safe vehicle data updates via ConcurrentHashMap.
     * 3) Coordinate conversion (world -> screen), drawing background/roads/TLS/vehicles.
     * 4) Vehicle filtering via Filter interface.
     */
    public static class MapPanel extends JPanel {

        // Vehicle and TLS data caches (thread-safe maps prevent ConcurrentModificationException)
        private final Map<String, Point2D.Double> vehicles = new ConcurrentHashMap<>();
        private final Map<String, String> vehicleTypes = new ConcurrentHashMap<>();
        private final Map<String, Double> vehicleSpeeds = new ConcurrentHashMap<>();
        private final Map<String, Double> vehicleAngles = new ConcurrentHashMap<>();  // heading in radians
        private final Map<String, String> tlsStates = new ConcurrentHashMap<>();      // current TLS strings
        private final Filter filter;

        // View transform state: zoom, rotation (radians), pan (x/y in pixels)
        private double viewZoom = 1.0;
        private double viewRotationRad = 0.0;
        private double viewPanX = 0.0;
        private double viewPanY = 0.0;

        // Mouse interaction state: last mouse position, pan/rotate dragging flags
        private Point lastMouse = null;
        private boolean draggingPan = false;
        private boolean draggingRotate = false;

        // NEW Phase 3: Selection and tracking
        private volatile String trackedVehicleId = null;
        private volatile boolean roadblockMode = false;

        // Cached background textures (generated once per size)
        private BufferedImage bgTextureNight = null;
        private BufferedImage bgTextureDay = null;
        private int lastBgWidth = -1;
        private int lastBgHeight = -1;

        public void setRoadblockMode(boolean enabled) { this.roadblockMode = enabled; }
        public boolean isRoadblockMode() { return roadblockMode; }
        public void clearSelection() { trackedVehicleId = null; }
        public String getTrackedVehicleId() { return trackedVehicleId; }

        /*
         * MapPanel: one of the most important classes because it enables user interaction with the panel.
         */
        // Constructor: pass filter and install interaction listeners.
        public MapPanel(Filter filter) {
            this.filter = filter;
            setOpaque(true);
            setFocusable(true);
            setMinimumSize(new Dimension(400, 300));
            installMapInteraction();

            // Weather animation timer (approx 60fps)
            new javax.swing.Timer(16, e -> {
                if (IS_RAIN_MODE) {
                    repaint();
                }
            }).start();
        }

        /**
         * Install map interaction listeners.
         * Design:
         * 1) Use MouseAdapter to handle press/release/drag/wheel/click.
         * 2) Key binding: press R to reset view.
         * 3) After each interaction call repaint() to trigger paintComponent.
         *
         * Thread-safety note: all view state changes happen on the EDT (Swing event thread).
         */
        private void installMapInteraction() {
            MouseAdapter ma = new MouseAdapter() {
                @Override public void mousePressed(MouseEvent e) {
                    requestFocusInWindow();
                    lastMouse = e.getPoint();
                    draggingPan = SwingUtilities.isLeftMouseButton(e);     // left button -> pan
                    draggingRotate = SwingUtilities.isRightMouseButton(e); // right button -> rotate
                }
                @Override public void mouseReleased(MouseEvent e) {
                    lastMouse = null;
                    draggingPan = false;
                    draggingRotate = false;
                }
                @Override public void mouseDragged(MouseEvent e) {
                    if (lastMouse == null) { lastMouse = e.getPoint(); return; }
                    int dx = e.getX() - lastMouse.x;
                    int dy = e.getY() - lastMouse.y;

                    if (draggingPan) {
                        viewPanX += dx;
                        viewPanY += dy;
                        repaint(); // repaint after panning
                    } else if (draggingRotate) {
                        viewRotationRad += dx * 0.01;
                        repaint(); // repaint after rotating
                    }
                    lastMouse = e.getPoint();
                }
                @Override public void mouseClicked(MouseEvent e) {
                    if (e.getClickCount() >= 2) {
                        resetView(); // double-click resets view
                        return;
                    }
                    
                    // Single click: handle interaction
                    handleMapClick(e.getX(), e.getY());
                }
                @Override public void mouseWheelMoved(MouseWheelEvent e) {
                    requestFocusInWindow();
                    double wheel = e.getPreciseWheelRotation();

                    if (e.isShiftDown()) {
                        // Shift + wheel -> rotate
                        viewRotationRad += (-wheel) * 0.10;
                        repaint();
                        return;
                    }

                    // Wheel zoom: zoom around cursor position (more natural for user)
                    Point pFinal = e.getPoint();
                    Point2D.Double pBase = inverseViewTransform(pFinal.x, pFinal.y);

                    double zoomFactor = Math.pow(1.12, -wheel);
                    double newZoom = clamp(viewZoom * zoomFactor, 0.20, 12.0); // clamp zoom range

                    viewZoom = newZoom;
                    solvePanForFixedBasePoint(pBase.x, pBase.y, pFinal.x, pFinal.y);
                    repaint(); // repaint after zooming
                }
            };

            // Register mouse listeners
            addMouseListener(ma);
            addMouseMotionListener(ma);
            addMouseWheelListener(ma);

            // Key binding: press R to reset view.
            getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_R, 0), "resetView");
            getActionMap().put("resetView", new AbstractAction() {
                @Override public void actionPerformed(ActionEvent e) { resetView(); }
            });
        }

        // Reset view state (zoom=1, rotation=0, pan=0).
        private void resetView() {
            viewZoom = 1.0;
            viewRotationRad = 0.0;
            viewPanX = 0.0;
            viewPanY = 0.0;
            trackedVehicleId = null; // stop tracking on reset
            repaint();
        }

        private void handleMapClick(int sx, int sy) {
            Bounds b = getActiveBounds();
            Point2D.Double wp = screenToWorld(sx, sy, b);
            
            if (roadblockMode) {
                // Find nearest edge and toggle roadblock
                String nearestEdge = findNearestEdge(wp.x, wp.y);
                if (nearestEdge != null) {
                    toggleRoadblock(nearestEdge);
                    repaint();
                }
            } else {
                // Find nearest vehicle
                String nearestVeh = findNearestVehicle(wp.x, wp.y);
                if (nearestVeh != null) {
                    trackedVehicleId = nearestVeh;
                    System.out.println("Now tracking vehicle: " + trackedVehicleId);
                } else {
                    trackedVehicleId = null;
                }
                repaint();
            }
        }

        private String findNearestVehicle(double wx, double wy) {
            String best = null;
            double minDist = Double.MAX_VALUE;
            // threshold for click: roughly 5 meters in world units
            double threshold = 10.0; 

            for (Map.Entry<String, Point2D.Double> e : vehicles.entrySet()) {
                double dist = e.getValue().distance(wx, wy);
                if (dist < minDist && dist < threshold) {
                    minDist = dist;
                    best = e.getKey();
                }
            }
            return best;
        }

        private String findNearestEdge(double wx, double wy) {
            String best = null;
            double minDist = Double.MAX_VALUE;
            double threshold = 15.0;

            for (RoadGeom rg : ROAD_GEOMS) {
                // Check distance to polyline
                double dist = distToPolyline(wx, wy, rg.xy);
                if (dist < minDist && dist < threshold) {
                    minDist = dist;
                    best = rg.edgeId;
                }
            }
            return best;
        }

        private double distToPolyline(double px, double py, double[] xy) {
            double minDist = Double.MAX_VALUE;
            for (int i = 0; i < xy.length - 2; i += 2) {
                double d = distToSegment(px, py, xy[i], xy[i+1], xy[i+2], xy[i+3]);
                if (d < minDist) minDist = d;
            }
            return minDist;
        }

        private double distToSegment(double px, double py, double x1, double y1, double x2, double y2) {
            double l2 = (x2-x1)*(x2-x1) + (y2-y1)*(y2-y1);
            if (l2 == 0) return Math.sqrt((px-x1)*(px-x1) + (py-y1)*(py-y1));
            double t = ((px-x1)*(x2-x1) + (py-y1)*(y2-y1)) / l2;
            t = Math.max(0, Math.min(1, t));
            double rx = x1 + t * (x2-x1);
            double ry = y1 + t * (y2-y1);
            return Math.sqrt((px-rx)*(px-rx) + (py-ry)*(py-ry));
        }

        private void toggleRoadblock(String edgeId) {
            if (ACTIVE_ROADBLOCKS.contains(edgeId)) {
                ACTIVE_ROADBLOCKS.remove(edgeId);
                LiveConnectionSumo.QUEUE_ROADBLOCK_CMD.add(new LiveConnectionSumo.RoadblockCmd(edgeId, false));
            } else {
                ACTIVE_ROADBLOCKS.add(edgeId);
                LiveConnectionSumo.QUEUE_ROADBLOCK_CMD.add(new LiveConnectionSumo.RoadblockCmd(edgeId, true));
            }
        }

        // Clamp values to a given range.
        private static double clamp(double v, double lo, double hi) {
            return Math.max(lo, Math.min(hi, v));
        }

        // Apply view transform (zoom + rotation + pan) to screen coordinates.
        private Point2D.Double applyViewTransform(double x, double y) {
            double cx = getWidth() / 2.0;
            double cy = getHeight() / 2.0;

            double bx = x - cx;
            double by = y - cy;

            double cos = Math.cos(viewRotationRad);
            double sin = Math.sin(viewRotationRad);

            double sx = bx * viewZoom;
            double sy = by * viewZoom;

            double rx = sx * cos - sy * sin;
            double ry = sx * sin + sy * cos;

            return new Point2D.Double(cx + rx + viewPanX, cy + ry + viewPanY);
        }

        // Inverse view transform: convert screen coordinate back to base screen coordinate
        // (used when computing zoom around cursor).
        private Point2D.Double inverseViewTransform(double sx, double sy) {
            double cx = getWidth() / 2.0;
            double cy = getHeight() / 2.0;

            double dx = sx - cx - viewPanX;
            double dy = sy - cy - viewPanY;

            double cos = Math.cos(viewRotationRad);
            double sin = Math.sin(viewRotationRad);

            double rbx = dx * cos + dy * sin;
            double rby = -dx * sin + dy * cos;

            double bx = rbx / Math.max(1e-9, viewZoom);
            double by = rby / Math.max(1e-9, viewZoom);

            return new Point2D.Double(cx + bx, cy + by);
        }

        // Compute pan so that the same base point stays under the cursor after zoom.
        private void solvePanForFixedBasePoint(double baseX, double baseY, double finalX, double finalY) {
            double cx = getWidth() / 2.0;
            double cy = getHeight() / 2.0;

            double bx = baseX - cx;
            double by = baseY - cy;

            double cos = Math.cos(viewRotationRad);
            double sin = Math.sin(viewRotationRad);

            double sx = bx * viewZoom;
            double sy = by * viewZoom;

            double rx = sx * cos - sy * sin;
            double ry = sx * sin + sy * cos;

            viewPanX = finalX - cx - rx;
            viewPanY = finalY - cy - ry;
        }

        /**
         * Thread-safe vehicle updates.
         * Design: clear then batch put, to avoid partial updates and reduce flicker.
         */
        public void updateVehicles(Map<String, Point2D.Double> newPos,
                                   Map<String, String> newTypes,
                                   Map<String, Double> newSpeeds) {
            // Compute heading angles from position deltas before clearing old data
            if (newPos != null) {
                for (Map.Entry<String, Point2D.Double> e : newPos.entrySet()) {
                    String id = e.getKey();
                    Point2D.Double newP = e.getValue();
                    Point2D.Double oldP = vehicles.get(id);
                    if (oldP != null) {
                        double dx = newP.x - oldP.x;
                        double dy = newP.y - oldP.y;
                        if (dx * dx + dy * dy > 0.01) {
                            vehicleAngles.put(id, Math.atan2(dy, dx));
                        }
                    }
                }
            }
            vehicles.clear(); vehicleTypes.clear(); vehicleSpeeds.clear();
            if (newPos != null) vehicles.putAll(newPos);
            if (newTypes != null) vehicleTypes.putAll(newTypes);
            if (newSpeeds != null) vehicleSpeeds.putAll(newSpeeds);
            // Clean up angles for removed vehicles
            vehicleAngles.keySet().retainAll(vehicles.keySet());
            repaint();
        }

        public void updateTlsStates(Map<String, String> newStates) {
            tlsStates.clear();
            if (newStates != null) tlsStates.putAll(newStates);
            // repaint happens implicitly with updateVehicles usually, but we can do it here too:
            repaint();
        }

        // Compute current scale based on bounds and panel size.
        private double currentScale(Bounds b) {
            double panelW = Math.max(1, getWidth());
            double panelH = Math.max(1, getHeight());
            double worldW = Math.max(1e-9, b.maxX - b.minX);
            double worldH = Math.max(1e-9, b.maxY - b.minY);
            return Math.min(panelW / worldW, panelH / worldH) * viewZoom;
        }

        // Convert world coordinates to screen coordinates (including view transform).
        private Point worldToScreen(double wx, double wy, Bounds b) {
            Point2D.Double base = baseWorldToScreen(wx, wy, b);
            Point2D.Double v = applyViewTransform(base.x, base.y);
            return new Point((int) Math.round(v.x), (int) Math.round(v.y));
        }

        // Base world->screen conversion (fit-to-panel only, no view transform).
        private Point2D.Double baseWorldToScreen(double wx, double wy, Bounds b) {
            double panelW = Math.max(1, getWidth());
            double panelH = Math.max(1, getHeight());

            double worldW = Math.max(1e-9, b.maxX - b.minX);
            double worldH = Math.max(1e-9, b.maxY - b.minY);

            double fit = Math.min(panelW / worldW, panelH / worldH);
            double contentW = worldW * fit;
            double contentH = worldH * fit;

            double xPad = (panelW - contentW) / 2.0;
            double yPad = (panelH - contentH) / 2.0;

            double sx = xPad + (wx - b.minX) * fit;
            double sy = yPad + (wy - b.minY) * fit;

            // SUMO Y-axis is up, screen Y-axis is down, so flip Y.
            double screenY = panelH - sy;
            return new Point2D.Double(sx, screenY);
        }

        // Convert screen coordinates back to world coordinates.
        public Point2D.Double screenToWorld(int sx, int sy, Bounds b) {
            Point2D.Double base = inverseViewTransform(sx, sy);
            return baseScreenToWorld(base.x, base.y, b);
        }

        private Point2D.Double baseScreenToWorld(double baseSx, double baseSy, Bounds b) {
            double panelW = Math.max(1, getWidth());
            double panelH = Math.max(1, getHeight());

            double worldW = Math.max(1e-9, b.maxX - b.minX);
            double worldH = Math.max(1e-9, b.maxY - b.minY);

            double fit = Math.min(panelW / worldW, panelH / worldH);
            double contentW = worldW * fit;
            double contentH = worldH * fit;

            double xPad = (panelW - contentW) / 2.0;
            double yPad = (panelH - contentH) / 2.0;

            // Inverse of: screenY = panelH - (yPad + (wy - b.minY) * fit)
            double wy = (panelH - baseSy - yPad) / fit + b.minY;
            double wx = (baseSx - xPad) / fit + b.minX;

            return new Point2D.Double(wx, wy);
        }

        // Build a Path2D for a lane.
        private Path2D.Double buildPath(double[] xy, Bounds b) {
            Path2D.Double path = new Path2D.Double();
            Point p0 = worldToScreen(xy[0], xy[1], b);
            path.moveTo(p0.x, p0.y);
            for (int k = 2; k < xy.length; k += 2) {
                Point pk = worldToScreen(xy[k], xy[k + 1], b);
                path.lineTo(pk.x, pk.y);
            }
            return path;
        }

        // Draw realistic terrain background.
        private void drawBackground(Graphics2D g2) {
            int w = getWidth();
            int h = getHeight();

            // Cache background texture - regenerate only when size changes
            if (w != lastBgWidth || h != lastBgHeight) {
                lastBgWidth = w;
                lastBgHeight = h;

                // Create night texture
                bgTextureNight = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
                Graphics2D ng2 = bgTextureNight.createGraphics();
                ng2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                GradientPaint nightGrad = new GradientPaint(0, 0, new Color(0x050A10), w, h, new Color(0x020408));
                ng2.setPaint(nightGrad);
                ng2.fillRect(0, 0, w, h);
                Random nightRng = new Random(999);
                for (int i = 0; i < 600; i++) {
                    int tx = nightRng.nextInt(Math.max(1, w));
                    int ty = nightRng.nextInt(Math.max(1, h));
                    int shade = 5 + nightRng.nextInt(10);
                    ng2.setColor(new Color(shade, shade + 5, shade, 30));
                    ng2.fillOval(tx, ty, 2 + nightRng.nextInt(3), 2 + nightRng.nextInt(3));
                }
                ng2.dispose();

                // Create day texture
                bgTextureDay = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
                Graphics2D dg2 = bgTextureDay.createGraphics();
                dg2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                GradientPaint dayGrad = new GradientPaint(0, 0, new Color(0x1A2E1A), w, h, new Color(0x152415));
                dg2.setPaint(dayGrad);
                dg2.fillRect(0, 0, w, h);
                Random dayRng = new Random(999);
                for (int i = 0; i < 600; i++) {
                    int tx = dayRng.nextInt(Math.max(1, w));
                    int ty = dayRng.nextInt(Math.max(1, h));
                    int shade = 25 + dayRng.nextInt(20);
                    dg2.setColor(new Color(shade, shade + 15 + dayRng.nextInt(10), shade, 30 + dayRng.nextInt(25)));
                    dg2.fillOval(tx, ty, 2 + dayRng.nextInt(3), 2 + dayRng.nextInt(3));
                }
                dg2.dispose();
            }

            // Draw cached background
            g2.drawImage(IS_NIGHT_MODE ? bgTextureNight : bgTextureDay, 0, 0, null);
        }

        // Draw buildings with 3D isometric effect.
        private void drawBuildings(Graphics2D g2, Bounds b) {
            List<BuildingData> blds = BUILDINGS;
            if (blds == null || blds.isEmpty()) return;
            double sc = currentScale(b);

            for (BuildingData bd : blds) {
                Point s = worldToScreen(bd.wx, bd.wy, b);
                int bw = Math.max(4, (int)(bd.width * sc * 0.6));
                int bh = Math.max(3, (int)(bd.depth * sc * 0.6));
                int isoOff = Math.max(2, bd.floors * 2); // 3D height offset

                int bx = s.x - bw / 2;
                int by = s.y - bh / 2;

                // Side face (3D depth)
                g2.setColor(bd.sideColor);
                int[] sxPts = {bx + bw, bx + bw + isoOff, bx + bw + isoOff, bx + bw};
                int[] syPts = {by, by - isoOff, by + bh - isoOff, by + bh};
                g2.fillPolygon(sxPts, syPts, 4);

                // Top face (roof)
                g2.setColor(bd.roofColor);
                int[] rxPts = {bx, bx + isoOff, bx + bw + isoOff, bx + bw};
                int[] ryPts = {by, by - isoOff, by - isoOff, by};
                g2.fillPolygon(rxPts, ryPts, 4);

                // Front face
                g2.setColor(bd.wallColor);
                g2.fillRect(bx, by, bw, bh);

                // Building outline
                g2.setColor(new Color(0, 0, 0, 60));
                g2.setStroke(new BasicStroke(0.8f));
                g2.drawRect(bx, by, bw, bh);

                // Windows (lit)
                Random winRng = new Random(bd.seed);
                int winCols = Math.max(1, bw / 5);
                int winRows = Math.max(1, bh / 5);
                for (int wr = 0; wr < winRows; wr++) {
                    for (int wc = 0; wc < winCols; wc++) {
                        boolean isDark = winRng.nextDouble() < 0.35;
                        if (!IS_NIGHT_MODE && isDark) continue; 
                        // At night, more windows are lit, maybe some are completely dark.
                        if (IS_NIGHT_MODE && winRng.nextDouble() < 0.20) continue;

                        int wx = bx + 2 + wc * (bw - 4) / Math.max(1, winCols);
                        int wy = by + 2 + wr * (bh - 4) / Math.max(1, winRows);
                        int ww = Math.max(1, (bw - 4) / Math.max(1, winCols) - 1);
                        int whi = Math.max(1, (bh - 4) / Math.max(1, winRows) - 1);
                        
                        // Warm window glow
                        int warmR = 200 + winRng.nextInt(55);
                        int warmG = 180 + winRng.nextInt(50);
                        int warmB = 80 + winRng.nextInt(60);
                        
                        if (IS_NIGHT_MODE) {
                            g2.setColor(new Color(warmR, warmG, warmB, 220 + winRng.nextInt(35)));
                        } else {
                            g2.setColor(new Color(warmR, warmG, warmB, 140 + winRng.nextInt(80)));
                        }
                        g2.fillRect(wx, wy, ww, whi);
                    }
                }
            }
        }

        // Draw trees.
        private void drawGreenery(Graphics2D g2, Bounds b) {
            List<TreeData> trees = TREES;
            if (trees == null || trees.isEmpty()) return;
            double sc = currentScale(b);

            for (TreeData t : trees) {
                Point s = worldToScreen(t.wx, t.wy, b);
                int r = Math.max(3, (int)(t.size * 3 * sc * 0.4));

                // Tree shadow
                g2.setColor(new Color(0, 0, 0, 30));
                g2.fillOval(s.x - r + 2, s.y - r + 2, r * 2, r * 2);

                // Tree crown (dark green circle with variation)
                int gr = 40 + (t.size * 7 % 30);
                g2.setColor(new Color(20 + (t.size * 5), gr + t.size * 10, 15 + t.size * 3, 180));
                g2.fillOval(s.x - r, s.y - r, r * 2, r * 2);

                // Lighter center highlight
                int hr = Math.max(1, r / 2);
                g2.setColor(new Color(40, gr + 25, 25, 100));
                g2.fillOval(s.x - hr, s.y - hr - 1, hr * 2, hr * 2);
            }
        }

        // Draw roads in layers: outline -> shoulder -> surface -> markings (better visual depth).
        private void drawRoads(Graphics2D g2, Bounds b) {
            if (ROAD_GEOMS == null || ROAD_GEOMS.isEmpty()) return;

            double sc = currentScale(b);

            // Realistic asphalt road colors
            Color outline = new Color(0x1A1A1A);
            Color road = new Color(0x3A3A3A);         // asphalt gray
            Color roadInternal = new Color(0x333333);  // junction asphalt
            Color shoulder = new Color(0x4A4A4A);      // shoulder
            Color marking = new Color(255, 220, 50, 160); // yellow center lines

            if (SHOW_HEATMAP) {
                outline = new Color(0x020202);
                road = new Color(0x0A0A0A);
                roadInternal = new Color(0x080808);
                shoulder = new Color(0x111111);
                marking = new Color(50, 50, 50, 100);
            }

            // Sidewalk layer (before roads)
            for (RoadGeom rg : ROAD_GEOMS) {
                if (rg.internal) continue;
                if (rg.laneIndex != 0) continue;
                if (rg.xy.length < 4) continue;
                float lanePx = (float) Math.max(ROAD_MIN_PX, rg.laneWidth * sc * ROAD_THICKNESS_MULT);
                Path2D path = buildPath(rg.xy, b);
                g2.setStroke(new BasicStroke(lanePx + 10.0f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g2.setColor(SHOW_HEATMAP ? new Color(0x151515) : new Color(0x606060)); // sidewalk gray
                g2.draw(path);
            }

            // Step 1: draw road outline
            for (RoadGeom rg : ROAD_GEOMS) {
                if (!DRAW_INTERNAL_CONNECTORS && rg.internal) continue;
                if (rg.xy.length < 4) continue;

                float lanePx = (float) Math.max(ROAD_MIN_PX, rg.laneWidth * sc * ROAD_THICKNESS_MULT);
                if (rg.internal) lanePx = Math.max(3.0f, lanePx * 0.70f);

                Path2D path = buildPath(rg.xy, b);
                g2.setStroke(new BasicStroke(lanePx + 6.0f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g2.setColor(outline);
                g2.draw(path);
            }

            // Step 2: draw shoulder
            for (RoadGeom rg : ROAD_GEOMS) {
                if (!DRAW_INTERNAL_CONNECTORS && rg.internal) continue;
                if (rg.xy.length < 4) continue;

                float lanePx = (float) Math.max(ROAD_MIN_PX, rg.laneWidth * sc * ROAD_THICKNESS_MULT);
                if (rg.internal) lanePx = Math.max(3.0f, lanePx * 0.70f);

                Path2D path = buildPath(rg.xy, b);
                g2.setStroke(new BasicStroke(lanePx + 2.0f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g2.setColor(shoulder);
                g2.draw(path);
            }

            // Step 3: draw road surface
            for (RoadGeom rg : ROAD_GEOMS) {
                if (!DRAW_INTERNAL_CONNECTORS && rg.internal) continue;
                if (rg.xy.length < 4) continue;

                float lanePx = (float) Math.max(ROAD_MIN_PX, rg.laneWidth * sc * ROAD_THICKNESS_MULT);
                if (rg.internal) lanePx = Math.max(3.0f, lanePx * 0.70f);

                Path2D path = buildPath(rg.xy, b);
                g2.setStroke(new BasicStroke(lanePx, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g2.setColor(rg.internal ? roadInternal : road);
                g2.draw(path);
            }

            // Step 4: draw lane markings (only lane index 0, non-internal)
            if (DRAW_LANE_MARKINGS) {
                for (RoadGeom rg : ROAD_GEOMS) {
                    if (rg.internal) continue;
                    if (rg.laneIndex != 0) continue;
                    if (rg.xy.length < 4) continue;

                    float lanePx = (float) Math.max(ROAD_MIN_PX, rg.laneWidth * sc * ROAD_THICKNESS_MULT);
                    Path2D path = buildPath(rg.xy, b);

                    float markW = Math.max(1.5f, lanePx * 0.10f);
                    float dashA = Math.max(10f, lanePx * 1.2f);
                    float dashB = Math.max(8f, lanePx * 0.9f);
                    float[] dash = new float[]{dashA, dashB};

                    // Yellow center dashes
                    g2.setStroke(new BasicStroke(markW, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 10f, dash, 0f));
                    g2.setColor(marking);
                    g2.draw(path);

                    // White edge lines (solid)
                    g2.setStroke(new BasicStroke(Math.max(0.8f, markW * 0.6f), BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND));
                    g2.setColor(new Color(255, 255, 255, 60));
                    g2.draw(path);
                }
            }
        }

        // Draw realistic traffic light poles.
        private void drawTlsMarkers(Graphics2D g2, Bounds b) {
            Map<String, Point2D.Double> pos = TLS_POSITIONS;
            if (pos == null || pos.isEmpty()) return;

            Font oldF = g2.getFont();
            Font f = new Font("SansSerif", Font.BOLD, 9);
            g2.setFont(f);
            FontMetrics fm = g2.getFontMetrics();

            for (Map.Entry<String, Point2D.Double> e : pos.entrySet()) {
                String tlsId = e.getKey();
                Point2D.Double p = e.getValue();
                if (p == null) continue;

                Point s = worldToScreen(p.x, p.y, b);
                int sx = s.x, sy = s.y;
                String tag = TLS_LABELS != null ? TLS_LABELS.getOrDefault(tlsId, tlsId) : tlsId;

                // Pole
                g2.setColor(new Color(0x4A4A4A));
                g2.fillRect(sx - 1, sy - 20, 3, 22);

                // Signal housing (dark box with 3 lights)
                g2.setColor(new Color(0x1A1A1A));
                g2.fillRoundRect(sx - 5, sy - 22, 11, 20, 4, 4);
                g2.setColor(new Color(0x333333));
                g2.drawRoundRect(sx - 5, sy - 22, 11, 20, 4, 4);

                // Determine dominant color from state string
                String stateStr = tlsStates.get(tlsId);
                char dom = 'R'; // default red
                if (stateStr != null) {
                    if (stateStr.toLowerCase().contains("g")) dom = 'G';
                    else if (stateStr.toLowerCase().contains("y")) dom = 'Y';
                    else if (stateStr.toLowerCase().contains("r")) dom = 'R';
                    else dom = 'O'; // Off
                }

                // Red light (dim if off, bright if on)
                g2.setColor(dom == 'R' ? new Color(255, 60, 60, 240) : new Color(80, 20, 20, 180));
                g2.fillOval(sx - 2, sy - 20, 5, 5);
                
                // Yellow light
                g2.setColor(dom == 'Y' ? new Color(255, 200, 40, 240) : new Color(80, 70, 20, 180));
                g2.fillOval(sx - 2, sy - 14, 5, 5);
                
                // Green light
                g2.setColor(dom == 'G' ? new Color(60, 255, 90, 240) : new Color(20, 80, 30, 180));
                g2.fillOval(sx - 2, sy - 8, 5, 5);

                // Light glow halo on the active light
                if (dom == 'G') {
                    g2.setColor(new Color(60, 255, 90, 40));
                    g2.fillOval(sx - 8, sy - 14, 17, 17);
                } else if (dom == 'Y') {
                    g2.setColor(new Color(255, 200, 40, 40));
                    g2.fillOval(sx - 8, sy - 20, 17, 17);
                } else if (dom == 'R') {
                    g2.setColor(new Color(255, 60, 60, 40));
                    g2.fillOval(sx - 8, sy - 26, 17, 17);
                }

                // Label tag
                int tw = fm.stringWidth(tag);
                int th = fm.getAscent();
                int bx = sx + 10;
                int by = sy - 18;

                g2.setColor(new Color(0, 0, 0, 180));
                g2.fillRoundRect(bx, by, tw + 8, th + 4, 6, 6);
                g2.setColor(new Color(255, 255, 255, 180));
                g2.drawString(tag, bx + 4, by + th);
            }
            g2.setFont(oldF);
        }

        // Draw a realistic top-down vehicle with rotation, optional heatmap, optional headlights.
        private void drawVehicle(Graphics2D g2, int sx, int sy, String type, double angleRad, double speed, boolean isTracked) {
            if (isTracked) {
                // Tracking highlight halo
                g2.setColor(new Color(34, 211, 238, 70));
                g2.fillOval(sx - 25, sy - 25, 50, 50);
                g2.setColor(new Color(34, 211, 238, 120));
                g2.setStroke(new BasicStroke(2.0f));
                g2.drawOval(sx - 20, sy - 20, 40, 40);
                
                // Tracked ID tag
                g2.setFont(new Font("Inter", Font.BOLD, 11));
                g2.setColor(new Color(34, 211, 238));
                g2.drawString("TRACKING", sx + 15, sy - 20);
            }

            if (SHOW_HEATMAP) {
                // Color mapping: 0m/s (Red) -> 12m/s (~43km/h, Green)
                float ratio = (float) Math.max(0.0, Math.min(1.0, speed / 12.0));
                
                // Color interpolation: Red to Yellow to Green
                int r, g;
                if (ratio < 0.5f) {
                    r = 255; 
                    g = (int) (255 * (ratio * 2)); 
                } else {
                    r = (int) (255 * (1 - (ratio - 0.5f) * 2));
                    g = 255;
                }
                
                // Draw glowing blob
                g2.setColor(new Color(r, g, 0, 80));
                g2.fillOval(sx - 10, sy - 10, 20, 20);
                
                g2.setColor(new Color(r, g, 0, 220));
                g2.fillOval(sx - 4, sy - 4, 8, 8);
                return; // skip realistic drawing
            }

            Graphics2D vg = (Graphics2D) g2.create();
            try {
                vg.translate(sx, sy);
                vg.rotate(-angleRad); // SUMO Y is up, screen Y is down

                if (Main.TYPE_CAR.equals(type)) {
                    drawCar(vg);
                } else if (Main.TYPE_TRUCK.equals(type)) {
                    drawTruck(vg);
                } else if (Main.TYPE_AMBULANCE.equals(type)) {
                    drawAmbulance(vg);
                } else {
                    drawBus(vg);
                }

                if (IS_NIGHT_MODE) { // Headlight cones
                    vg.setColor(new Color(255, 255, 200, 60)); // Transparent yellow-white
                    int headOff = Main.TYPE_CAR.equals(type) ? 7 : 13; // Front of vehicle
                    int[] hx = {headOff, headOff + 70, headOff + 70, headOff};
                    int[] hy = {-2, -25, 25, 2};
                    vg.fillPolygon(hx, hy, 4);

                    // Faded outer cone
                    vg.setColor(new Color(255, 255, 200, 20)); 
                    int[] hx2 = {headOff, headOff + 100, headOff + 100, headOff};
                    int[] hy2 = {-2, -40, 40, 2};
                    vg.fillPolygon(hx2, hy2, 4);
                }
            } finally {
                vg.dispose(); // Avoid resource leak
            }
        }

        private void drawRainOverlay(Graphics2D g2) {
            int w = getWidth();
            int h = getHeight();
            // Darken slightly globally during rain
            g2.setColor(new Color(50, 60, 80, 50));
            g2.fillRect(0, 0, w, h);

            long ms = System.currentTimeMillis();
            Random rng = new Random(12345); // Fixed seed structural positions
            
            g2.setColor(new Color(200, 230, 255, 90));
            g2.setStroke(new BasicStroke(1.0f));

            for (int i = 0; i < 400; i++) {
                // Drop falling speed & angle
                double rawY = rng.nextDouble() * h + (ms * (0.4 + rng.nextDouble() * 0.4));
                double dropY = rawY % h;
                double dropX = rng.nextDouble() * w;
                
                // Add slant for wind
                int px = (int) dropX;
                int py = (int) dropY;
                int lineLen = 10 + rng.nextInt(15);
                int slant = 3 + rng.nextInt(4);

                g2.drawLine(px, py, px - slant, py + lineLen);
            }
        }

        // Realistic top-down ambulance.
        private void drawAmbulance(Graphics2D g) {
            // Shadow
            g.setColor(new Color(0, 0, 0, 40));
            g.fillRoundRect(-9, -4, 18, 9, 4, 4);

            // Body (White van style)
            g.setColor(new Color(250, 250, 250)); 
            g.fillRoundRect(-8, -4, 16, 9, 3, 3);
            g.setColor(new Color(200, 200, 200));
            g.drawRoundRect(-8, -4, 16, 9, 3, 3);

            // Red stripe/cross
            g.setColor(new Color(220, 20, 20));
            g.fillRect(-2, -4, 4, 9);
            g.fillRect(-6, 0, 12, 2);

            // Windshield
            g.setColor(new Color(160, 210, 255, 180));
            g.fillRect(5, -3, 2, 7);

            // Flashing emergency lights (blue/red) based on time
            long t = System.currentTimeMillis();
            boolean flash = (t % 500) < 250;
            g.setColor(flash ? new Color(255, 0, 0, 240) : new Color(50, 0, 0, 150));
            g.fillOval(2, -4, 3, 3); // left light
            g.setColor(!flash ? new Color(0, 50, 255, 240) : new Color(0, 10, 100, 150));
            g.fillOval(2, 2, 3, 3); // right light

            // Glowing halo for siren lights
            if (flash) {
                g.setColor(new Color(255, 0, 0, 50));
                g.fillOval(-3, -9, 13, 13);
            } else {
                g.setColor(new Color(0, 50, 255, 50));
                g.fillOval(-3, -3, 13, 13);
            }

            // Headlights
            g.setColor(new Color(255, 255, 200, 220));
            g.fillRect(8, -3, 1, 2);
            g.fillRect(8, 2, 1, 2);

            // Wheels
            g.setColor(new Color(0x1A1A1A));
            g.fillRect(-6, -5, 3, 1);
            g.fillRect(-6, 5, 3, 1);
            g.fillRect(4, -5, 3, 1);
            g.fillRect(4, 5, 3, 1);
        }

        // Realistic top-down car.
        private void drawCar(Graphics2D g) {
            // Shadow
            g.setColor(new Color(0, 0, 0, 40));
            g.fillRoundRect(-6, -3, 13, 8, 4, 4);

            // Body
            g.setColor(new Color(0xDC2626)); // red car
            g.fillRoundRect(-6, -4, 12, 7, 4, 4);

            // Roof / cabin
            g.setColor(new Color(0xB91C1C));
            g.fillRoundRect(-3, -3, 6, 5, 3, 3);

            // Windshield (front)
            g.setColor(new Color(160, 210, 255, 160));
            g.fillRect(4, -3, 2, 5);

            // Rear window
            g.setColor(new Color(160, 210, 255, 120));
            g.fillRect(-5, -2, 2, 3);

            // Headlights
            g.setColor(new Color(255, 255, 200, 220));
            g.fillRect(6, -3, 1, 2);
            g.fillRect(6, 0, 1, 2);

            // Taillights
            g.setColor(new Color(255, 30, 30, 200));
            g.fillRect(-7, -3, 1, 2);
            g.fillRect(-7, 0, 1, 2);

            // Wheels
            g.setColor(new Color(0x1A1A1A));
            g.fillRect(-4, -5, 3, 1);
            g.fillRect(-4, 3, 3, 1);
            g.fillRect(2, -5, 3, 1);
            g.fillRect(2, 3, 3, 1);
        }

        // Realistic top-down truck.
        private void drawTruck(Graphics2D g) {
            // Shadow
            g.setColor(new Color(0, 0, 0, 40));
            g.fillRoundRect(-10, -4, 22, 10, 3, 3);

            // Cargo/trailer (rear, larger)
            g.setColor(new Color(0xE5E7EB)); // light gray cargo
            g.fillRect(-10, -4, 14, 8);
            g.setColor(new Color(0x9CA3AF));
            g.drawRect(-10, -4, 14, 8);

            // Cab (front, smaller)
            g.setColor(new Color(0x2563EB)); // blue cab
            g.fillRoundRect(4, -3, 7, 6, 3, 3);

            // Cab windshield
            g.setColor(new Color(160, 210, 255, 170));
            g.fillRect(9, -2, 2, 4);

            // Headlights
            g.setColor(new Color(255, 255, 200, 220));
            g.fillRect(11, -2, 1, 1);
            g.fillRect(11, 1, 1, 1);

            // Taillights
            g.setColor(new Color(255, 30, 30, 180));
            g.fillRect(-11, -3, 1, 2);
            g.fillRect(-11, 1, 1, 2);

            // Wheels (dual rear axle)
            g.setColor(new Color(0x1A1A1A));
            g.fillRect(-8, -5, 3, 1);
            g.fillRect(-8, 4, 3, 1);
            g.fillRect(-4, -5, 3, 1);
            g.fillRect(-4, 4, 3, 1);
            g.fillRect(5, -4, 3, 1);
            g.fillRect(5, 3, 3, 1);
        }

        // Realistic top-down bus.
        private void drawBus(Graphics2D g) {
            // Shadow
            g.setColor(new Color(0, 0, 0, 40));
            g.fillRoundRect(-13, -4, 28, 10, 4, 4);

            // Body
            g.setColor(new Color(0xF59E0B)); // classic yellow/amber bus
            g.fillRoundRect(-13, -4, 26, 8, 4, 4);

            // Stripe
            g.setColor(new Color(0xD97706));
            g.fillRect(-12, -1, 24, 2);

            // Windows (row of small blue rects)
            g.setColor(new Color(160, 210, 255, 150));
            for (int wi = -10; wi <= 8; wi += 3) {
                g.fillRect(wi, -3, 2, 2);
                g.fillRect(wi, 1, 2, 2);
            }

            // Windshield (front)
            g.setColor(new Color(160, 220, 255, 180));
            g.fillRect(11, -3, 2, 6);

            // Headlights
            g.setColor(new Color(255, 255, 200, 220));
            g.fillRect(13, -3, 1, 2);
            g.fillRect(13, 1, 1, 2);

            // Taillights
            g.setColor(new Color(255, 30, 30, 180));
            g.fillRect(-14, -3, 1, 2);
            g.fillRect(-14, 1, 1, 2);

            // Wheels
            g.setColor(new Color(0x1A1A1A));
            g.fillRect(-11, -5, 3, 1);
            g.fillRect(-11, 4, 3, 1);
            g.fillRect(7, -5, 3, 1);
            g.fillRect(7, 4, 3, 1);
        }

        /**
         * The paint loop.
         * Swing uses double-buffering by default, so we draw to the Graphics object.
         * Draw order: background -> roads -> TLS -> vehicles (ensures correct layering).
         */
        @Override protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            Graphics2D g2 = (Graphics2D) g;

            // Anti-aliasing makes lines and vehicles smoother (less jagged).
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

            Bounds b = getActiveBounds();

            // Tracked vehicle follow logic
            if (trackedVehicleId != null) {
                Point2D.Double p = vehicles.get(trackedVehicleId);
                if (p != null) {
                    centerOnWorldPoint(p.x, p.y, b);
                }
            }

            // Draw order: terrain -> buildings -> trees -> roads -> TLS -> vehicles
            drawBackground(g2);
            drawBuildings(g2, b);
            drawGreenery(g2, b);
            drawRoads(g2, b);
            drawRoadblocks(g2, b); // Show roadblock icons/red shades
            drawTlsMarkers(g2, b);

            // Draw vehicles from live data
            for (Map.Entry<String, Point2D.Double> e : vehicles.entrySet()) {
                String id = e.getKey();
                Point2D.Double p = e.getValue();
                if (p == null) continue;

                String type = vehicleTypes.getOrDefault(id, Main.TYPE_CAR);
                double sp = vehicleSpeeds.getOrDefault(id, 0.0);

                if (filter != null && !filter.allows(type, sp)) continue;

                Point s = worldToScreen(p.x, p.y, b);
                double angle = vehicleAngles.getOrDefault(id, 0.0);
                boolean isTracked = id.equals(trackedVehicleId);
                drawVehicle(g2, s.x, s.y, type, angle, sp, isTracked);
            }

            if (IS_RAIN_MODE) {
                drawRainOverlay(g2);
            }
        }

        private void drawRoadblocks(Graphics2D g2, Bounds b) {
            if (ACTIVE_ROADBLOCKS.isEmpty()) return;
            double sc = currentScale(b);
            g2.setColor(new Color(220, 20, 20, 180));
            
            for (String edgeId : ACTIVE_ROADBLOCKS) {
                // Find road geom
                for (RoadGeom rg : ROAD_GEOMS) {
                    if (rg.edgeId.equals(edgeId)) {
                        Path2D path = buildPath(rg.xy, b);
                        float strokeW = (float) Math.max(ROAD_MIN_PX, rg.laneWidth * sc * ROAD_THICKNESS_MULT);
                        g2.setStroke(new BasicStroke(strokeW + 4.0f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                        g2.draw(path);
                        
                        // Draw warning symbols/text?
                        Point p = worldToScreen(rg.xy[0], rg.xy[1], b);
                        g2.setFont(new Font("Arial", Font.BOLD, 12));
                        g2.drawString("🚧 BLOCKED", p.x, p.y);
                    }
                }
            }
        }

        private void centerOnWorldPoint(double wx, double wy, Bounds b) {
            Point2D.Double base = baseWorldToScreen(wx, wy, b);
            double cx = getWidth() / 2.0;
            double cy = getHeight() / 2.0;

            double cos = Math.cos(viewRotationRad);
            double sin = Math.sin(viewRotationRad);

            // Center relative to view
            double bx = (base.x - cx) * viewZoom;
            double by = (base.y - cy) * viewZoom;

            double rx = bx * cos - by * sin;
            double ry = bx * sin + by * cos;

            viewPanX = -rx;
            viewPanY = -ry;
        }
    }

    // ===================== Trend chart panel =====================
    /**
     * Static inner class: TrendChartPanel
     * Purpose: Draw live trend charts for avg wait time, throughput, and congestion.
     * Thread-safety: uses synchronized blocks when adding/reading data.
     */
    /*
     * TrendChartPanel:
     * Displays current traffic status via line charts:
     * average wait time, throughput, congestion index.
     */
    public static class TrendChartPanel extends JPanel {
        private final java.util.List<Double> avgWaitSec = new ArrayList<>();
        private final java.util.List<Double> throughputVph = new ArrayList<>();
        private final java.util.List<Double> congestion = new ArrayList<>();
        private final int maxPoints;

        public TrendChartPanel(int maxPoints) {
            this.maxPoints = Math.max(30, maxPoints);
            setMinimumSize(new Dimension(280, 150));
            setOpaque(true);
            setBackground(new Color(0x0B1220));
        }

        public void addSample(double avgWait, double thr, double cong) {
            synchronized (this) {
                push(avgWaitSec, avgWait);
                push(throughputVph, thr);
                push(congestion, cong);
            }
            repaint();
        }

        private void push(java.util.List<Double> series, double v) {
            series.add(v);
            while (series.size() > maxPoints) series.remove(0);
        }

        @Override protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            Graphics2D g2 = (Graphics2D) g;
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

            int w = getWidth(), h = getHeight();

            // Gradient background
            GradientPaint bgGp = new GradientPaint(0, 0, new Color(0x0B1220), 0, h, new Color(0x0A0E1A));
            g2.setPaint(bgGp);
            g2.fillRoundRect(0, 0, w, h, 12, 12);

            int pad = 12;
            int chartX = pad, chartY = pad + 10, chartW = w - 2 * pad, chartH = h - 2 * pad - 10;

            // Chart border with glow
            g2.setColor(new Color(59, 130, 246, 30));
            g2.drawRoundRect(chartX - 1, chartY - 1, chartW + 2, chartH + 2, 10, 10);
            g2.setColor(new Color(255, 255, 255, 20));
            g2.drawRoundRect(chartX, chartY, chartW, chartH, 10, 10);

            // Grid lines
            g2.setColor(new Color(255, 255, 255, 12));
            g2.setStroke(new BasicStroke(0.5f));
            for (int i = 1; i <= 4; i++) {
                int gy = chartY + (chartH * i / 5);
                g2.drawLine(chartX + 2, gy, chartX + chartW - 2, gy);
            }
            for (int i = 1; i <= 5; i++) {
                int gx = chartX + (chartW * i / 6);
                g2.drawLine(gx, chartY + 2, gx, chartY + chartH - 2);
            }

            java.util.List<Double> a, t, c;
            synchronized (this) {
                a = new ArrayList<>(avgWaitSec);
                t = new ArrayList<>(throughputVph);
                c = new ArrayList<>(congestion);
            }

            if (a.size() < 2) {
                g2.setColor(new Color(255, 255, 255, 80));
                g2.setFont(new Font("SansSerif", Font.ITALIC, 11));
                g2.drawString("Waiting for data...", chartX + chartW / 2 - 50, chartY + chartH / 2);
                // Draw legend even when no data
                drawLegend(g2, chartX, chartY - 8);
                return;
            }

            // Draw series with gradient fills
            drawSeriesWithFill(g2, a, chartX, chartY, chartW, chartH, new Color(0x10B981), "AvgWait(s)");
            drawSeriesWithFill(g2, t, chartX, chartY, chartW, chartH, new Color(0x3B82F6), "VPH");
            drawSeriesWithFill(g2, c, chartX, chartY, chartW, chartH, new Color(0xEF4444), "Cong");

            // Draw legend at top
            drawLegend(g2, chartX, chartY - 8);
        }

        private void drawLegend(Graphics2D g2, int x, int y) {
            g2.setFont(new Font("SansSerif", Font.BOLD, 9));
            Color[] cols = { new Color(0x10B981), new Color(0x3B82F6), new Color(0xEF4444) };
            String[] names = { "AvgWait", "VPH", "Cong" };
            int lx = x + 4;
            for (int i = 0; i < 3; i++) {
                // Colored dot
                g2.setColor(cols[i]);
                g2.fillOval(lx, y - 6, 7, 7);
                // Label
                g2.setColor(new Color(cols[i].getRed(), cols[i].getGreen(), cols[i].getBlue(), 200));
                g2.drawString(names[i], lx + 10, y);
                lx += g2.getFontMetrics().stringWidth(names[i]) + 22;
            }
        }

        private void drawSeriesWithFill(Graphics2D g2, java.util.List<Double> series,
                                        int x, int y, int w, int h, Color col, String name) {

            double min = Double.POSITIVE_INFINITY, max = Double.NEGATIVE_INFINITY;
            for (double v : series) {
                if (Double.isNaN(v) || Double.isInfinite(v)) continue;
                min = Math.min(min, v);
                max = Math.max(max, v);
            }
            if (!(min < Double.POSITIVE_INFINITY) || !(max > Double.NEGATIVE_INFINITY)) return;
            if (Math.abs(max - min) < 1e-9) { max = min + 1.0; }

            int n = series.size();
            double dx = (n <= 1) ? 1 : (w - 6) / (double) (n - 1);

            // Build polygon for fill
            int[] xPts = new int[n + 2];
            int[] yPts = new int[n + 2];
            int baseline = y + h - 3;

            for (int i = 0; i < n; i++) {
                double v = series.get(i);
                xPts[i] = x + 3 + (int) Math.round(i * dx);
                yPts[i] = y + h - 3 - (int) Math.round((v - min) / (max - min) * (h - 6));
            }
            // Close polygon
            xPts[n] = xPts[n - 1];
            yPts[n] = baseline;
            xPts[n + 1] = xPts[0];
            yPts[n + 1] = baseline;

            // Gradient fill under line
            GradientPaint fillGp = new GradientPaint(
                    0, y, new Color(col.getRed(), col.getGreen(), col.getBlue(), 35),
                    0, y + h, new Color(col.getRed(), col.getGreen(), col.getBlue(), 5));
            g2.setPaint(fillGp);
            g2.fillPolygon(xPts, yPts, n + 2);

            // Line
            g2.setStroke(new BasicStroke(2.0f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g2.setColor(new Color(col.getRed(), col.getGreen(), col.getBlue(), 200));

            for (int i = 1; i < n; i++) {
                g2.drawLine(xPts[i - 1], yPts[i - 1], xPts[i], yPts[i]);
            }

            // Endpoint dot with glow
            int lastX = xPts[n - 1], lastY = yPts[n - 1];
            g2.setColor(new Color(col.getRed(), col.getGreen(), col.getBlue(), 50));
            g2.fillOval(lastX - 5, lastY - 5, 10, 10);
            g2.setColor(col);
            g2.fillOval(lastX - 3, lastY - 3, 6, 6);
            g2.setColor(new Color(255, 255, 255, 180));
            g2.fillOval(lastX - 1, lastY - 1, 2, 2);
        }
    }

    // ===================== Utility: render component to image =====================
    /**
     * Render a Swing component to a BufferedImage.
     * Use case: export screenshot, save current map view, include in PDF.
     *
     * @param comp component to render
     * @param fallbackW fallback width if component size is invalid
     * @param fallbackH fallback height if component size is invalid
     * @return rendered image
     */
    /*
     * Export functionality: users can export the current view as an image or PDF.
     */
    public static BufferedImage renderComponentToImage(JComponent comp, int fallbackW, int fallbackH) {
        int w = comp.getWidth();
        int h = comp.getHeight();

        if (w <= 0 || h <= 0) {
            w = fallbackW;
            h = fallbackH;
            comp.setSize(w, h);
            comp.doLayout();
        }

        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g2 = img.createGraphics();
        try {
            g2.setColor(Color.WHITE);
            g2.fillRect(0, 0, w, h);
            // Print everything on the component (including child components)
            comp.printAll(g2);
        } finally {
            // Release graphics resources (avoid memory leaks)
            g2.dispose();
        }
        return img;
    }
}
