// ===================== GUI.java (Enhanced Premium UI) =====================
package org.example;

import javax.swing.*;
import javax.swing.border.TitledBorder;
import javax.swing.plaf.basic.BasicScrollBarUI;
import java.awt.*;
import java.awt.event.*;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.util.Hashtable;
import java.util.Locale;

public final class GUI {

    private GUI() {}

    // ===================== Enhanced UI Theme =====================
    private static final Color BG_DARK       = new Color(0x0A0F1E);   // deeper dark background
    private static final Color BG_PANEL      = new Color(0x0E1525);   // side panel bg
    private static final Color BG_CARD       = new Color(0x131B2E);   // card background

    private static final Color ACCENT_BLUE   = new Color(0x3B82F6);
    private static final Color ACCENT_GREEN  = new Color(0x10B981);
    private static final Color ACCENT_RED    = new Color(0xEF4444);
    private static final Color ACCENT_AMBER  = new Color(0xF59E0B);
    private static final Color ACCENT_PURPLE = new Color(0x8B5CF6);
    private static final Color ACCENT_CYAN   = new Color(0x06B6D4);

    private static final Color TEXT_PRIMARY   = new Color(0xF1F5F9);
    private static final Color TEXT_SECONDARY = new Color(0x94A3B8);
    private static final Color TEXT_MUTED     = new Color(0x64748B);
    private static final Color BORDER_COL     = new Color(0x1E293B);

    // Gradient colors for panels
    private static final Color GRAD_TOP    = new Color(0x0E1525);
    private static final Color GRAD_BOTTOM = new Color(0x0A1020);

    // ===================== FILTER STATE =====================
    public static class VehicleFilter implements MapVisualisation.Filter {
        public volatile boolean showCars = true;
        public volatile boolean showTrucks = true;
        public volatile boolean showBuses = true;
        public volatile double minSpeedMps = 0.0;

        private boolean allowsType(String type) {
            if (Main.TYPE_CAR.equals(type)) return showCars;
            if (Main.TYPE_TRUCK.equals(type)) return showTrucks;
            if (Main.TYPE_BUS.equals(type)) return showBuses;
            return true;
        }

        @Override
        public boolean allows(String type, double speedMps) {
            return allowsType(type) && speedMps >= minSpeedMps;
        }
    }

    public static final VehicleFilter FILTER = new VehicleFilter();

    // ===================== UI Labels =====================
    private static final JLabel activeVehiclesLabel  = new JLabel("Active Vehicles (all): 0");
    private static final JLabel visibleVehiclesLabel = new JLabel("Visible Vehicles (filtered): 0");
    private static final JLabel byTypeLabel          = new JLabel("By Type: car=0 truck=0 bus=0");

    private static final JLabel avgWaitLabel    = new JLabel("Avg Wait Time: 0.0 s (0.00 min)");
    private static final JLabel congestionLabel = new JLabel("Congestion Index: 0.00 (stopped=0)");
    private static final JLabel throughputLabel  = new JLabel("Throughput: 0.0 v/h (last 300 s)");
    private static final JLabel meanSpeedLabel   = new JLabel("Mean Speed: 0.00 m/s");

    private static final JLabel tlStateLabel = new JLabel("TL: -");

    // Status label for bottom bar
    private static final JLabel statusBarLabel = new JLabel("  ⏸  Simulation Idle");

    // ===================== UI Parts holder =====================
    private static class UiParts {
        JFrame frame;
        MapVisualisation.MapPanel mapPanel;
        MapVisualisation.TrendChartPanel trendChart;

        JButton startBtn, stopBtn, exportBtn, exportPdfBtn;
        JButton carBtn, truckBtn, busBtn, ambulanceBtn;
        JButton tlRedBtn, tlGreenBtn, tlResetBtn;
        JButton roadblockBtn, clearSelectBtn;
        JButton muteBtn;

        JSlider simSpeedSlider, minSpeedSlider, volumeSlider;
        JTextField numVehiclesField;
        JComboBox<VehicleInjection.RouteDef> routeCombo;
        JComboBox<TrafficControl.TlsItem> tlCombo;

        JCheckBox showCarsCb, showTrucksCb, showBusesCb;
        JCheckBox ruleBasedTlsCb;
        
        // Visual effects checkboxes
        JCheckBox nightModeCb, rainModeCb, heatmapCb;

        JLabel minSpeedValueLabel;
    }

    // ===================== Launch =====================
    public static void launch() {
        setSystemLookAndFeel();

        UiParts ui = new UiParts();

        ui.frame = buildFrame();

        // Create map panel (center, resizable)
        ui.mapPanel = buildMapPanel();

        // Create controls scroll pane (left panel)
        JScrollPane controlsScroll = buildControlsPanel(ui);

        // Create metrics panel (right panel)
        JPanel metricsPanel = buildMetricsPanel(ui);

        // Left split pane: Controls | Map
        JSplitPane leftSplit = new JSplitPane(
                JSplitPane.HORIZONTAL_SPLIT,
                controlsScroll,
                ui.mapPanel
        );
        leftSplit.setContinuousLayout(true);
        leftSplit.setDividerLocation(460);
        leftSplit.setOneTouchExpandable(true);

        // Main split pane: [Controls|Map] | Metrics
        JSplitPane mainSplit = new JSplitPane(
                JSplitPane.HORIZONTAL_SPLIT,
                leftSplit,
                metricsPanel
        );
        mainSplit.setContinuousLayout(true);
        mainSplit.setDividerLocation(-1); // Use proportional sizing
        mainSplit.setResizeWeight(1.0);  // Give all extra space to the left component
        mainSplit.setOneTouchExpandable(true);

        ui.frame.add(mainSplit, BorderLayout.CENTER);

        // Status bar at bottom
        JPanel statusBar = buildStatusBar();
        ui.frame.add(statusBar, BorderLayout.SOUTH);

        ui.frame.setLocationRelativeTo(null);
        ui.frame.setVisible(true);

        Runnable onStopped = () -> {
            statusBarLabel.setText("  ⏹  Simulation Stopped");
            statusBarLabel.setForeground(ACCENT_RED);
            ui.frame.dispose();
            System.exit(0);
        };

        TrafficControl trafficControl = new TrafficControl(ui.tlCombo, tlStateLabel);

        LiveConnectionSumo live = new LiveConnectionSumo(
                ui.frame,
                ui.mapPanel,
                ui.trendChart,
                FILTER,
                activeVehiclesLabel,
                visibleVehiclesLabel,
                byTypeLabel,
                avgWaitLabel,
                congestionLabel,
                throughputLabel,
                meanSpeedLabel,
                tlStateLabel,
                ui.routeCombo,
                ui.tlCombo,
                trafficControl,
                onStopped
        );

        wireActions(ui, live, trafficControl);

        Logging.LOG.info("UI ready. Scenarios + long variants will populate after SUMO starts.");
    }

    // ===================== Frame =====================
    private static JFrame buildFrame() {
        JFrame frame = new JFrame("Traffic Grid Simulation");
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        frame.setSize(1320, 750);
        frame.setMinimumSize(new Dimension(1100, 600));
        frame.setLayout(new BorderLayout(0, 0));
        frame.getContentPane().setBackground(BG_DARK);

        // Try to set icon to a traffic-themed color
        try {
            BufferedImage icon = new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g2 = icon.createGraphics();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(ACCENT_GREEN);
            g2.fillOval(4, 4, 24, 24);
            g2.setColor(Color.WHITE);
            g2.fillPolygon(new int[]{12, 22, 12}, new int[]{8, 16, 24}, 3);
            g2.dispose();
            frame.setIconImage(icon);
        } catch (Exception ignore) {}

        return frame;
    }

    // ===================== Map panel =====================
    private static MapVisualisation.MapPanel buildMapPanel() {
        MapVisualisation.MapPanel mapPanel = new MapVisualisation.MapPanel(FILTER);
        mapPanel.setBackground(new Color(0x0B1120));
        return mapPanel;
    }

    // ===================== Status Bar =====================
    private static JPanel buildStatusBar() {
        JPanel bar = new JPanel(new BorderLayout()) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setColor(new Color(0x080D1A));
                g2.fillRect(0, 0, getWidth(), getHeight());
                // Top border line with gradient
                GradientPaint gp = new GradientPaint(0, 0, new Color(ACCENT_BLUE.getRGB() & 0x40FFFFFF, true),
                        getWidth(), 0, new Color(ACCENT_PURPLE.getRGB() & 0x40FFFFFF, true));
                g2.setPaint(gp);
                g2.fillRect(0, 0, getWidth(), 1);
                g2.dispose();
            }
        };
        bar.setPreferredSize(new Dimension(0, 32));
        bar.setOpaque(false);

        statusBarLabel.setFont(new Font("SansSerif", Font.BOLD, 11));
        statusBarLabel.setForeground(TEXT_SECONDARY);
        bar.add(statusBarLabel, BorderLayout.WEST);

        JLabel versionLabel = new JLabel("Traffic Simulation v2.0  ");
        versionLabel.setFont(new Font("SansSerif", Font.PLAIN, 10));
        versionLabel.setForeground(TEXT_MUTED);
        bar.add(versionLabel, BorderLayout.EAST);

        return bar;
    }

    // ===================== Left controls (scrollable) =====================
    private static JScrollPane buildControlsPanel(UiParts ui) {

        Font titleFont = new Font("SansSerif", Font.BOLD, 13);
        Font subtitleFont = new Font("SansSerif", Font.BOLD, 11);

        // Gradient panel background
        JPanel controls = new JPanel() {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                GradientPaint gp = new GradientPaint(0, 0, GRAD_TOP, 0, getHeight(), GRAD_BOTTOM);
                g2.setPaint(gp);
                g2.fillRect(0, 0, getWidth(), getHeight());
                g2.dispose();
            }
        };
        controls.setLayout(new BoxLayout(controls, BoxLayout.Y_AXIS));
        controls.setOpaque(false);

        // Panel title with glow border
        styleTitledBorder(controls, "⚙  Simulation Controls");

        // ===================== Widgets create =====================

        // Start/Stop with emoji
        ui.startBtn = new JButton("▶  Start");
        ui.stopBtn = new JButton("⏹  Stop");

        // Speed slider
        JLabel speedLabel = makeSectionHeader("⚡ Speed", titleFont);
        ui.simSpeedSlider = buildSpeedSlider();

        // Export
        ui.exportBtn = new JButton("📊 Export CSV");
        ui.exportPdfBtn = new JButton("📄 Export PDF");

        // Route dropdown
        JLabel routeLabel = makeSectionHeader("🗺  Scenario (4 long variants)", subtitleFont);
        ui.routeCombo = new JComboBox<>();
        ui.routeCombo.setEnabled(false);
        styleComboBox(ui.routeCombo);
        ui.routeCombo.setMaximumSize(new Dimension(320, 32));
        ui.routeCombo.setAlignmentX(Component.LEFT_ALIGNMENT);

        // Vehicles count text field
        JLabel numVehiclesLabel = makeSectionHeader("🚗 Vehicles", titleFont);
        ui.numVehiclesField = new JTextField("10");
        ui.numVehiclesField.setFont(new Font("SansSerif", Font.BOLD, 14));
        ui.numVehiclesField.setAlignmentX(Component.LEFT_ALIGNMENT);
        ui.numVehiclesField.setPreferredSize(new Dimension(160, 30));
        ui.numVehiclesField.setMaximumSize(new Dimension(160, 30));
        ui.numVehiclesField.setBackground(BG_CARD);
        ui.numVehiclesField.setForeground(TEXT_PRIMARY);
        ui.numVehiclesField.setCaretColor(ACCENT_CYAN);
        ui.numVehiclesField.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(BORDER_COL, 1, true),
                BorderFactory.createEmptyBorder(4, 8, 4, 8)
        ));

        // Spawn type buttons
        JLabel vehicleTypeLabel = makeSectionHeader("🏎  Spawn Type", titleFont);
        ui.carBtn = new JButton("🚗 Car");
        ui.truckBtn = new JButton("🚛 Truck");
        ui.busBtn = new JButton("🚌 Bus");
        ui.ambulanceBtn = new JButton("🚑 Amb");

        JPanel vehicleTypePanel = new JPanel(new GridLayout(1, 4, 4, 0));
        vehicleTypePanel.setOpaque(false);
        vehicleTypePanel.setAlignmentX(Component.LEFT_ALIGNMENT);
        vehicleTypePanel.add(ui.carBtn);
        vehicleTypePanel.add(ui.truckBtn);
        vehicleTypePanel.add(ui.busBtn);
        vehicleTypePanel.add(ui.ambulanceBtn);

        // Map filters checkboxes
        JLabel filterTitle = makeSectionHeader("🔍 Map Filters", titleFont);
        ui.showCarsCb  = styleCheckBox(new JCheckBox("  Show Cars", true));
        ui.showTrucksCb = styleCheckBox(new JCheckBox("  Show Trucks", true));
        ui.showBusesCb  = styleCheckBox(new JCheckBox("  Show Buses", true));

        // Min speed slider + label
        JLabel minSpeedTitle = makeSectionHeader("🏁 Min Speed Filter", subtitleFont);
        ui.minSpeedValueLabel = new JLabel(">= 0.0 m/s (0 km/h)");
        ui.minSpeedValueLabel.setForeground(ACCENT_CYAN);
        ui.minSpeedValueLabel.setFont(new Font("SansSerif", Font.BOLD, 12));
        ui.minSpeedValueLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        ui.minSpeedSlider = new JSlider(0, 35, 0);
        ui.minSpeedSlider.setMajorTickSpacing(5);
        ui.minSpeedSlider.setPaintTicks(true);
        ui.minSpeedSlider.setOpaque(false);
        ui.minSpeedSlider.setForeground(ACCENT_CYAN);
        ui.minSpeedSlider.setAlignmentX(Component.LEFT_ALIGNMENT);
        ui.minSpeedSlider.setMaximumSize(new Dimension(320, 44));

        // Traffic light controls
        JLabel tlLabel = makeSectionHeader("🚦 Traffic Light", titleFont);
        ui.tlCombo = new JComboBox<>();
        ui.tlCombo.setEnabled(false);
        styleComboBox(ui.tlCombo);
        ui.tlCombo.setMaximumSize(new Dimension(320, 32));
        ui.tlCombo.setAlignmentX(Component.LEFT_ALIGNMENT);

        ui.tlRedBtn = new JButton("🔴 Red");
        ui.tlGreenBtn = new JButton("🟢 Green");
        ui.tlResetBtn = new JButton("🔄 Reset");

        JPanel tlButtonPanel = new JPanel(new GridLayout(1, 3, 6, 0));
        tlButtonPanel.setOpaque(false);
        tlButtonPanel.setAlignmentX(Component.LEFT_ALIGNMENT);
        tlButtonPanel.add(ui.tlRedBtn);
        tlButtonPanel.add(ui.tlGreenBtn);
        tlButtonPanel.add(ui.tlResetBtn);

        // Rule-based TLS checkbox
        ui.ruleBasedTlsCb = styleCheckBox(new JCheckBox("  Rule-based TLS (stop/go)", false));

        ui.roadblockBtn = new JButton("🚧 Roadblock Mode: OFF");
        ui.clearSelectBtn = new JButton("🧹 Clear Selection");

        // Audio controls
        ui.muteBtn = new JButton("🔊 Mute: OFF");
        ui.volumeSlider = new JSlider(0, 100, 80);
        ui.volumeSlider.setOpaque(false);
        ui.volumeSlider.setForeground(ACCENT_CYAN);
        ui.volumeSlider.setAlignmentX(Component.LEFT_ALIGNMENT);
        ui.volumeSlider.setMaximumSize(new Dimension(320, 24));

        // ===================== Button Styling =====================
        styleGradientButton(ui.startBtn, ACCENT_GREEN, new Color(0x059669));
        styleGradientButton(ui.stopBtn, ACCENT_RED, new Color(0xDC2626));
        styleGradientButton(ui.exportBtn, ACCENT_BLUE, new Color(0x2563EB));
        styleGradientButton(ui.exportPdfBtn, ACCENT_PURPLE, new Color(0x7C3AED));

        styleGradientButton(ui.carBtn, ACCENT_BLUE, new Color(0x2563EB));
        styleGradientButton(ui.truckBtn, ACCENT_AMBER, new Color(0xD97706));
        styleGradientButton(ui.busBtn, ACCENT_CYAN, new Color(0x0891B2));
        styleGradientButton(ui.ambulanceBtn, ACCENT_RED, new Color(0xDC2626));

        styleGradientButton(ui.tlRedBtn, ACCENT_RED, new Color(0xDC2626));
        styleGradientButton(ui.tlGreenBtn, ACCENT_GREEN, new Color(0x059669));
        styleGradientButton(ui.tlResetBtn, ACCENT_BLUE, new Color(0x2563EB));

        styleGradientButton(ui.clearSelectBtn, new Color(0x4B5563), new Color(0x1F2937));
        styleGradientButton(ui.muteBtn, new Color(0x6366F1), new Color(0x4338CA));

        // ===================== Layout =====================
        controls.add(Box.createVerticalStrut(8));

        // Control buttons card
        JPanel controlCard = makeCard();
        controlCard.add(rowPanel(ui.startBtn, ui.stopBtn));
        controlCard.add(Box.createVerticalStrut(8));
        controlCard.add(rowPanel(ui.exportBtn, ui.exportPdfBtn));
        controls.add(controlCard);

        controls.add(Box.createVerticalStrut(10));

        // Speed card
        JPanel speedCard = makeCard();
        speedCard.add(speedLabel);
        speedCard.add(Box.createVerticalStrut(6));
        speedCard.add(ui.simSpeedSlider);
        controls.add(speedCard);

        controls.add(Box.createVerticalStrut(10));

        // Route card
        JPanel routeCard = makeCard();
        routeCard.add(routeLabel);
        routeCard.add(Box.createVerticalStrut(6));
        routeCard.add(ui.routeCombo);
        controls.add(routeCard);

        controls.add(Box.createVerticalStrut(10));

        // Vehicle injection card
        JPanel vehicleCard = makeCard();
        vehicleCard.add(numVehiclesLabel);
        vehicleCard.add(Box.createVerticalStrut(4));
        vehicleCard.add(ui.numVehiclesField);
        vehicleCard.add(Box.createVerticalStrut(10));
        vehicleCard.add(vehicleTypeLabel);
        vehicleCard.add(Box.createVerticalStrut(4));
        vehicleCard.add(vehicleTypePanel);
        controls.add(vehicleCard);

        controls.add(Box.createVerticalStrut(10));

        // Filters card
        JPanel filterCard = makeCard();
        filterCard.add(filterTitle);
        filterCard.add(Box.createVerticalStrut(6));
        filterCard.add(ui.showCarsCb);
        filterCard.add(ui.showTrucksCb);
        filterCard.add(ui.showBusesCb);
        filterCard.add(Box.createVerticalStrut(10));
        filterCard.add(minSpeedTitle);
        filterCard.add(Box.createVerticalStrut(2));
        filterCard.add(ui.minSpeedValueLabel);
        filterCard.add(Box.createVerticalStrut(2));
        filterCard.add(ui.minSpeedSlider);
        controls.add(filterCard);

        controls.add(Box.createVerticalStrut(10));

        // Traffic light card
        JPanel tlCard = makeCard();
        tlCard.add(tlLabel);
        tlCard.add(Box.createVerticalStrut(6));
        tlCard.add(ui.tlCombo);
        tlCard.add(Box.createVerticalStrut(6));
        tlCard.add(tlButtonPanel);
        tlCard.add(Box.createVerticalStrut(6));
        tlCard.add(ui.ruleBasedTlsCb);
        controls.add(tlCard);

        controls.add(Box.createVerticalStrut(10));

        // Visual effects card
        JLabel fxTitle = makeSectionHeader("✨ Visual Effects", titleFont);
        ui.nightModeCb = styleCheckBox(new JCheckBox("  🌙 Night Mode", false));
        ui.rainModeCb  = styleCheckBox(new JCheckBox("  🌧 Rain Weather", false));
        ui.heatmapCb   = styleCheckBox(new JCheckBox("  🔥 Congestion Heatmap", false));
        
        JPanel fxCard = makeCard();
        fxCard.add(fxTitle);
        fxCard.add(Box.createVerticalStrut(6));
        fxCard.add(ui.nightModeCb);
        fxCard.add(ui.rainModeCb);
        fxCard.add(ui.heatmapCb);
        controls.add(fxCard);

        controls.add(Box.createVerticalStrut(10));

        // Audio Card
        JLabel audioTitle = makeSectionHeader("🔊 Audio Settings", titleFont);
        JPanel audioCard = makeCard();
        audioCard.add(audioTitle);
        audioCard.add(Box.createVerticalStrut(6));
        audioCard.add(ui.muteBtn);
        audioCard.add(Box.createVerticalStrut(6));
        JLabel volLabel = new JLabel("Output Volume");
        volLabel.setForeground(TEXT_SECONDARY);
        volLabel.setFont(new Font("SansSerif", Font.ITALIC, 11));
        audioCard.add(volLabel);
        audioCard.add(ui.volumeSlider);
        controls.add(audioCard);

        controls.add(Box.createVerticalStrut(10));

        // Interactive Tools Card
        JLabel interactiveTitle = makeSectionHeader("🖱  Interactive Tools", titleFont);
        
        JPanel interactiveCard = makeCard();
        interactiveCard.add(interactiveTitle);
        interactiveCard.add(Box.createVerticalStrut(8));
        interactiveCard.add(ui.roadblockBtn);
        interactiveCard.add(Box.createVerticalStrut(4));
        interactiveCard.add(ui.clearSelectBtn);
        controls.add(interactiveCard);

        controls.add(Box.createVerticalStrut(12));
        controls.add(Box.createVerticalGlue());

        // ===================== Dark Scroll wrapper =====================
        JScrollPane controlsScroll = new JScrollPane(
                controls,
                ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
                ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER
        );

        controlsScroll.setBorder(BorderFactory.createEmptyBorder(0, 0, 0, 8)); // Padding for scrollbar
        controlsScroll.getVerticalScrollBar().setUnitIncrement(16);
        controlsScroll.getViewport().setBackground(BG_PANEL);
        controlsScroll.setMinimumSize(new Dimension(300, 0));

        // Custom dark scrollbar
        controlsScroll.getVerticalScrollBar().setUI(new DarkScrollBarUI());

        return controlsScroll;
    }

    // Speed slider with labels 1x..10x
    private static JSlider buildSpeedSlider() {
        JSlider s = new JSlider(1, 10, 1);
        s.setMajorTickSpacing(1);
        s.setPaintTicks(true);

        Hashtable<Integer, JLabel> speedLabelTable = new Hashtable<>();
        JLabel minL = new JLabel("1x"), maxL = new JLabel("10x");
        minL.setForeground(TEXT_SECONDARY);
        maxL.setForeground(TEXT_SECONDARY);
        minL.setFont(new Font("SansSerif", Font.BOLD, 10));
        maxL.setFont(new Font("SansSerif", Font.BOLD, 10));
        speedLabelTable.put(1, minL);
        speedLabelTable.put(10, maxL);

        s.setLabelTable(speedLabelTable);
        s.setPaintLabels(true);
        s.setOpaque(false);
        s.setForeground(ACCENT_BLUE);
        s.setAlignmentX(Component.LEFT_ALIGNMENT);
        s.setMaximumSize(new Dimension(320, 50));

        return s;
    }

    // ===================== Right metrics =====================
    private static JPanel buildMetricsPanel(UiParts ui) {
        JPanel metrics = new JPanel() {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                GradientPaint gp = new GradientPaint(0, 0, GRAD_TOP, 0, getHeight(), GRAD_BOTTOM);
                g2.setPaint(gp);
                g2.fillRect(0, 0, getWidth(), getHeight());
                g2.dispose();
            }
        };
        metrics.setLayout(new BoxLayout(metrics, BoxLayout.Y_AXIS));
        metrics.setOpaque(false);
        styleTitledBorder(metrics, "📊 Metrics");

        // Style labels with distinct colors per metric type
        Font metricsFont = new Font("SansSerif", Font.BOLD, 12);
        Font metricsValueFont = new Font("SansSerif", Font.BOLD, 11);

        // Vehicle count labels - cyan
        for (JLabel l : new JLabel[]{ activeVehiclesLabel, visibleVehiclesLabel, byTypeLabel }) {
            l.setForeground(ACCENT_CYAN);
            l.setFont(metricsValueFont);
        }

        // Performance labels - distinct colors
        avgWaitLabel.setForeground(ACCENT_GREEN);
        avgWaitLabel.setFont(metricsValueFont);
        congestionLabel.setForeground(ACCENT_AMBER);
        congestionLabel.setFont(metricsValueFont);
        throughputLabel.setForeground(ACCENT_BLUE);
        throughputLabel.setFont(metricsValueFont);
        meanSpeedLabel.setForeground(ACCENT_PURPLE);
        meanSpeedLabel.setFont(metricsValueFont);

        tlStateLabel.setForeground(TEXT_PRIMARY);
        tlStateLabel.setFont(new Font("Monospaced", Font.BOLD, 11));

        // Chart panel
        ui.trendChart = new MapVisualisation.TrendChartPanel(120);
        ui.trendChart.setAlignmentX(Component.LEFT_ALIGNMENT);

        // Layout with metric cards
        metrics.add(Box.createVerticalStrut(6));
        metrics.add(ui.trendChart);

        metrics.add(Box.createVerticalStrut(10));

        // Vehicle stats card
        JPanel vehicleStatsCard = makeMetricCard();
        JLabel vehicleHeader = new JLabel("🚗  Vehicle Stats");
        vehicleHeader.setForeground(TEXT_PRIMARY);
        vehicleHeader.setFont(metricsFont);
        vehicleHeader.setAlignmentX(Component.LEFT_ALIGNMENT);
        vehicleStatsCard.add(vehicleHeader);
        vehicleStatsCard.add(Box.createVerticalStrut(6));
        vehicleStatsCard.add(activeVehiclesLabel);
        vehicleStatsCard.add(Box.createVerticalStrut(3));
        vehicleStatsCard.add(visibleVehiclesLabel);
        vehicleStatsCard.add(Box.createVerticalStrut(3));
        vehicleStatsCard.add(byTypeLabel);
        metrics.add(vehicleStatsCard);

        metrics.add(Box.createVerticalStrut(8));

        // Performance card
        JPanel perfCard = makeMetricCard();
        JLabel perfHeader = new JLabel("📈  Performance");
        perfHeader.setForeground(TEXT_PRIMARY);
        perfHeader.setFont(metricsFont);
        perfHeader.setAlignmentX(Component.LEFT_ALIGNMENT);
        perfCard.add(perfHeader);
        perfCard.add(Box.createVerticalStrut(6));
        perfCard.add(avgWaitLabel);
        perfCard.add(Box.createVerticalStrut(3));
        perfCard.add(congestionLabel);
        perfCard.add(Box.createVerticalStrut(3));
        perfCard.add(throughputLabel);
        perfCard.add(Box.createVerticalStrut(3));
        perfCard.add(meanSpeedLabel);
        metrics.add(perfCard);

        metrics.add(Box.createVerticalStrut(8));

        // Traffic light card
        JPanel tlCard = makeMetricCard();
        JLabel tlHeader = new JLabel("🚦  Traffic Light");
        tlHeader.setForeground(TEXT_PRIMARY);
        tlHeader.setFont(metricsFont);
        tlHeader.setAlignmentX(Component.LEFT_ALIGNMENT);
        tlCard.add(tlHeader);
        tlCard.add(Box.createVerticalStrut(4));
        tlCard.add(tlStateLabel);
        metrics.add(tlCard);

        metrics.add(Box.createVerticalGlue());

        return metrics;
    }

    // ===================== Wiring actions =====================
    private static void wireActions(UiParts ui, LiveConnectionSumo live, TrafficControl trafficControl) {

        ui.startBtn.addActionListener(e -> {
            live.startSimulation();
            ui.startBtn.setEnabled(false);
            statusBarLabel.setText("  ▶  Simulation Running...");
            statusBarLabel.setForeground(ACCENT_GREEN);
        });

        ui.stopBtn.addActionListener(e -> {
            live.stopSimulation();
            statusBarLabel.setText("  ⏹  Stopping...");
            statusBarLabel.setForeground(ACCENT_AMBER);
        });

        ui.simSpeedSlider.addChangeListener(e -> {
            int factor = ui.simSpeedSlider.getValue();
            int delayMs = 110 - 10 * factor;
            live.setSpeedDelay(delayMs, factor);
            Logging.LOG.info("Sim speed set: " + factor + "x (delay=" + delayMs + "ms)");
        });

        ui.exportBtn.addActionListener(e -> {
            Object sel = ui.routeCombo.getSelectedItem();
            String routeName = (sel instanceof VehicleInjection.RouteDef)
                    ? ((VehicleInjection.RouteDef) sel).name
                    : "";
            BufferedImage chartImg = MapVisualisation.renderComponentToImage(ui.trendChart, 900, 320);
            live.exportMetricsCsv(ui.frame, routeName, chartImg);
        });

        ui.exportPdfBtn.addActionListener(e -> {
            Object sel = ui.routeCombo.getSelectedItem();
            String routeName = (sel instanceof VehicleInjection.RouteDef)
                    ? ((VehicleInjection.RouteDef) sel).name
                    : "";
            BufferedImage chartImg = MapVisualisation.renderComponentToImage(ui.trendChart, 900, 320);
            live.exportSummaryPdf(ui.frame, routeName, chartImg);
        });

        ui.muteBtn.addActionListener(e -> {
            SoundManager sm = SoundManager.getInstance();
            sm.setMuted(!sm.isMuted());
            ui.muteBtn.setText(sm.isMuted() ? "🔇 Muted" : "🔊 Mute: OFF");
            if (sm.isMuted()) {
                styleGradientButton(ui.muteBtn, new Color(0x9CA3AF), new Color(0x4B5563));
            } else {
                styleGradientButton(ui.muteBtn, new Color(0x6366F1), new Color(0x4338CA));
            }
        });

        ui.volumeSlider.addChangeListener(e -> {
            SoundManager.getInstance().setVolume(ui.volumeSlider.getValue() / 100.0f);
        });

        java.util.function.Supplier<Integer> numVehiclesSupplier = () -> {
            try { return Math.max(1, Integer.parseInt(ui.numVehiclesField.getText().trim())); }
            catch (Exception ex) { return 1; }
        };

        ui.carBtn.addActionListener(e -> VehicleInjection.injectVehicles(ui.frame, Main.TYPE_CAR,
                (VehicleInjection.RouteDef) ui.routeCombo.getSelectedItem(), numVehiclesSupplier.get()));
        ui.truckBtn.addActionListener(e -> VehicleInjection.injectVehicles(ui.frame, Main.TYPE_TRUCK,
                (VehicleInjection.RouteDef) ui.routeCombo.getSelectedItem(), numVehiclesSupplier.get()));
        ui.busBtn.addActionListener(e -> VehicleInjection.injectVehicles(ui.frame, Main.TYPE_BUS,
                (VehicleInjection.RouteDef) ui.routeCombo.getSelectedItem(), numVehiclesSupplier.get()));
        ui.ambulanceBtn.addActionListener(e -> VehicleInjection.injectVehicles(ui.frame, Main.TYPE_AMBULANCE,
                (VehicleInjection.RouteDef) ui.routeCombo.getSelectedItem(), 1)); // spawn 1 ambulance max per click

        ui.tlCombo.addActionListener(e -> {
            TrafficControl.TlsItem item = (TrafficControl.TlsItem) ui.tlCombo.getSelectedItem();
            trafficControl.setSelectedTls(item == null ? null : item.id);
        });

        ui.tlRedBtn.addActionListener(e -> {
            TrafficControl.TlsItem item = (TrafficControl.TlsItem) ui.tlCombo.getSelectedItem();
            String tlsId = (item == null) ? null : item.id;
            if (tlsId != null) trafficControl.forceTrafficLightRed(tlsId);
        });

        ui.tlGreenBtn.addActionListener(e -> {
            TrafficControl.TlsItem item = (TrafficControl.TlsItem) ui.tlCombo.getSelectedItem();
            String tlsId = (item == null) ? null : item.id;
            if (tlsId != null) trafficControl.forceTrafficLightGreen(tlsId);
        });

        ui.tlResetBtn.addActionListener(e -> trafficControl.resetAllForcedTrafficLights());

        ui.ruleBasedTlsCb.addActionListener(e ->
                trafficControl.setRuleBasedTlsEnabled(ui.ruleBasedTlsCb.isSelected()));

        ui.showCarsCb.addActionListener(e -> FILTER.showCars = ui.showCarsCb.isSelected());
        ui.showTrucksCb.addActionListener(e -> FILTER.showTrucks = ui.showTrucksCb.isSelected());
        ui.showBusesCb.addActionListener(e -> FILTER.showBuses = ui.showBusesCb.isSelected());

        ui.nightModeCb.addActionListener(e -> {
            MapVisualisation.IS_NIGHT_MODE = ui.nightModeCb.isSelected();
            // Optional: trigger immediate repaint if needed
        });
        ui.rainModeCb.addActionListener(e -> {
            MapVisualisation.IS_RAIN_MODE = ui.rainModeCb.isSelected();
        });
        ui.heatmapCb.addActionListener(e -> {
            MapVisualisation.SHOW_HEATMAP = ui.heatmapCb.isSelected();
        });

        ui.minSpeedSlider.addChangeListener(e -> {
            int v = ui.minSpeedSlider.getValue();
            FILTER.minSpeedMps = v;
            double kmh = v * 3.6;
            ui.minSpeedValueLabel.setText(
                    String.format(Locale.US, ">= %.1f m/s (%.0f km/h)", (double) v, kmh)
            );
        });

        // Interactive tool buttons
        ui.roadblockBtn.addActionListener(e -> {
            boolean current = ui.mapPanel.isRoadblockMode();
            ui.mapPanel.setRoadblockMode(!current);
            boolean now = ui.mapPanel.isRoadblockMode();
            ui.roadblockBtn.setText(now ? "🚧 Roadblock Mode: ON" : "🚧 Roadblock Mode: OFF");
            styleGradientButton(ui.roadblockBtn, 
                now ? ACCENT_RED : new Color(0x4B5563), 
                now ? new Color(0xDC2626) : new Color(0x1F2937));
        });

        ui.clearSelectBtn.addActionListener(e -> {
            ui.mapPanel.clearSelection();
            ui.mapPanel.repaint();
        });
    }

    // Look & Feel set
    private static void setSystemLookAndFeel() {
        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        } catch (Exception e) {
            Logging.LOG.log(java.util.logging.Level.WARNING, "LookAndFeel set failed", e);
        }
    }

    // ===================== CARD PANELS =====================
    // Create a card panel with rounded corners and subtle background
    private static JPanel makeCard() {
        JPanel card = new JPanel() {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

                // Card background
                g2.setColor(BG_CARD);
                g2.fill(new RoundRectangle2D.Float(0, 0, getWidth(), getHeight(), 14, 14));

                // Subtle top border glow
                g2.setColor(new Color(ACCENT_BLUE.getRed(), ACCENT_BLUE.getGreen(), ACCENT_BLUE.getBlue(), 30));
                g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 14, 14);

                g2.dispose();
            }
        };
        card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
        card.setOpaque(false);
        card.setAlignmentX(Component.LEFT_ALIGNMENT);
        card.setBorder(BorderFactory.createEmptyBorder(10, 12, 10, 12));
        return card;
    }

    // Metric card (right panel) - slightly different styling
    private static JPanel makeMetricCard() {
        JPanel card = new JPanel() {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

                g2.setColor(new Color(0x111827));
                g2.fill(new RoundRectangle2D.Float(0, 0, getWidth(), getHeight(), 12, 12));

                // Left accent line
                g2.setColor(new Color(ACCENT_BLUE.getRed(), ACCENT_BLUE.getGreen(), ACCENT_BLUE.getBlue(), 80));
                g2.fillRoundRect(0, 4, 3, getHeight() - 8, 3, 3);

                g2.dispose();
            }
        };
        card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
        card.setOpaque(false);
        card.setAlignmentX(Component.LEFT_ALIGNMENT);
        card.setBorder(BorderFactory.createEmptyBorder(8, 12, 8, 10));
        return card;
    }

    // ===================== UI HELPERS =====================

    // Gradient button with hover effects
    private static void styleGradientButton(AbstractButton b, Color topColor, Color bottomColor) {
        b.setFont(new Font("SansSerif", Font.BOLD, 11));
        b.setForeground(Color.WHITE);
        b.setFocusPainted(false);
        b.setBorderPainted(false);
        b.setContentAreaFilled(false);
        b.setOpaque(false);
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        b.setAlignmentX(Component.LEFT_ALIGNMENT);

        Dimension d = new Dimension(100, 30);
        b.setPreferredSize(d);
        b.setMinimumSize(new Dimension(60, 30));
        b.setMaximumSize(new Dimension(200, 30));

        // Custom painting for gradient + rounded corners
        b.setUI(new javax.swing.plaf.basic.BasicButtonUI() {
            @Override
            public void paint(Graphics g, JComponent c) {
                AbstractButton btn = (AbstractButton) c;
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

                int w = c.getWidth();
                int h = c.getHeight();

                Color t = topColor;
                Color bo = bottomColor;

                ButtonModel model = btn.getModel();
                if (model.isPressed()) {
                    // Darker on press
                    t = darken(topColor, 0.7f);
                    bo = darken(bottomColor, 0.7f);
                } else if (model.isRollover()) {
                    // Brighter on hover
                    t = brighten(topColor, 1.15f);
                    bo = brighten(bottomColor, 1.15f);
                }

                if (!btn.isEnabled()) {
                    t = new Color(0x374151);
                    bo = new Color(0x1F2937);
                }

                // Gradient fill
                GradientPaint gp = new GradientPaint(0, 0, t, 0, h, bo);
                g2.setPaint(gp);
                g2.fill(new RoundRectangle2D.Float(0, 0, w, h, 10, 10));

                // Subtle inner glow at top
                g2.setColor(new Color(255, 255, 255, 25));
                g2.fillRect(2, 1, w - 4, 1);

                g2.dispose();

                // Paint text (use super for text rendering)
                super.paint(g, c);
            }
        });

        // Enable rollover detection
        b.setRolloverEnabled(true);

        // Add mouse listener for repaint on hover
        b.addMouseListener(new MouseAdapter() {
            @Override public void mouseEntered(MouseEvent e) { b.repaint(); }
            @Override public void mouseExited(MouseEvent e)  { b.repaint(); }
        });
    }

    // Section header label with accent decoration
    private static JLabel makeSectionHeader(String text, Font font) {
        JLabel l = new JLabel(text);
        l.setForeground(TEXT_PRIMARY);
        l.setFont(font);
        l.setAlignmentX(Component.LEFT_ALIGNMENT);
        return l;
    }

    // Titled border helper with glow effect
    private static void styleTitledBorder(JPanel panel, String title) {
        TitledBorder tb = BorderFactory.createTitledBorder(
                BorderFactory.createLineBorder(BORDER_COL),
                title,
                TitledBorder.LEADING,
                TitledBorder.TOP,
                new Font("SansSerif", Font.BOLD, 13),
                TEXT_SECONDARY
        );

        panel.setBorder(BorderFactory.createCompoundBorder(
                tb,
                BorderFactory.createEmptyBorder(6, 10, 10, 18)
        ));
    }

    // Checkbox style helper - enhanced
    private static JCheckBox styleCheckBox(JCheckBox cb) {
        cb.setForeground(TEXT_PRIMARY);
        cb.setOpaque(false);
        cb.setFocusPainted(false);
        cb.setAlignmentX(Component.LEFT_ALIGNMENT);
        cb.setFont(new Font("SansSerif", Font.BOLD, 12));
        cb.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        return cb;
    }

    // ComboBox styling
    private static <T> void styleComboBox(JComboBox<T> combo) {
        combo.setPreferredSize(new Dimension(360, 30));
        combo.setMaximumSize(new Dimension(360, 30));
        combo.setAlignmentX(Component.LEFT_ALIGNMENT);
        combo.setBackground(BG_CARD);
        combo.setForeground(TEXT_PRIMARY);
        combo.setFont(new Font("SansSerif", Font.BOLD, 12));
        combo.setBorder(BorderFactory.createLineBorder(BORDER_COL, 1, true));

        combo.setUI(new javax.swing.plaf.basic.BasicComboBoxUI() {
            @Override
            protected JButton createArrowButton() {
                JButton btn = new JButton("▼");
                btn.setFont(new Font("SansSerif", Font.PLAIN, 10));
                btn.setBackground(BG_CARD);
                btn.setForeground(TEXT_SECONDARY);
                btn.setBorder(BorderFactory.createEmptyBorder(0, 8, 0, 8));
                btn.setFocusPainted(false);
                btn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
                return btn;
            }
            @Override
            public void paintCurrentValueBackground(Graphics g, Rectangle bounds, boolean hasFocus) {
                g.setColor(BG_CARD);
                g.fillRect(bounds.x, bounds.y, bounds.width, bounds.height);
            }
        });

        combo.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean isSelected, boolean cellHasFocus) {
                JLabel label = (JLabel) super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
                if (isSelected) {
                    label.setBackground(new Color(0x2563EB)); // Deep blue selection
                    label.setForeground(Color.WHITE);
                } else {
                    label.setBackground(BG_CARD); // Dark background
                    label.setForeground(TEXT_PRIMARY); // Default light gray text
                }
                label.setBorder(BorderFactory.createEmptyBorder(6, 8, 6, 8));
                return label;
            }
        });
    }

    // Row panel helper
    private static JPanel rowPanel(Component... comps) {
        JPanel p = new JPanel(new GridLayout(1, comps.length, 8, 0));
        p.setOpaque(false);
        p.setAlignmentX(Component.LEFT_ALIGNMENT);
        for (Component c : comps) p.add(c);
        return p;
    }

    // Color utility: darken
    private static Color darken(Color c, float factor) {
        return new Color(
                Math.max(0, (int)(c.getRed() * factor)),
                Math.max(0, (int)(c.getGreen() * factor)),
                Math.max(0, (int)(c.getBlue() * factor)),
                c.getAlpha()
        );
    }

    // Color utility: brighten
    private static Color brighten(Color c, float factor) {
        return new Color(
                Math.min(255, (int)(c.getRed() * factor)),
                Math.min(255, (int)(c.getGreen() * factor)),
                Math.min(255, (int)(c.getBlue() * factor)),
                c.getAlpha()
        );
    }

    // ===================== Custom Dark Scrollbar =====================
    private static class DarkScrollBarUI extends BasicScrollBarUI {
        @Override
        protected void configureScrollBarColors() {
            this.trackColor = new Color(0x0A0F1E);
            this.thumbColor = new Color(0x2D3748);
            this.thumbDarkShadowColor = new Color(0x1A202C);
            this.thumbHighlightColor = new Color(0x4A5568);
            this.thumbLightShadowColor = new Color(0x2D3748);
        }

        @Override
        protected JButton createDecreaseButton(int orientation) {
            return createZeroButton();
        }

        @Override
        protected JButton createIncreaseButton(int orientation) {
            return createZeroButton();
        }

        private JButton createZeroButton() {
            JButton b = new JButton();
            b.setPreferredSize(new Dimension(0, 0));
            b.setMinimumSize(new Dimension(0, 0));
            b.setMaximumSize(new Dimension(0, 0));
            return b;
        }

        @Override
        protected void paintTrack(Graphics g, JComponent c, Rectangle trackBounds) {
            g.setColor(new Color(0x0A0F1E));
            g.fillRect(trackBounds.x, trackBounds.y, trackBounds.width, trackBounds.height);
        }

        @Override
        protected void paintThumb(Graphics g, JComponent c, Rectangle thumbBounds) {
            if (thumbBounds.isEmpty() || !scrollbar.isEnabled()) return;

            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

            Color thumbCol = isDragging ? new Color(0x4A5568) : (isThumbRollover() ? new Color(0x3D4A5C) : new Color(0x2D3748));
            g2.setColor(thumbCol);
            g2.fill(new RoundRectangle2D.Float(
                    thumbBounds.x + 2, thumbBounds.y + 2,
                    thumbBounds.width - 4, thumbBounds.height - 4,
                    8, 8
            ));
            g2.dispose();
        }
    }
}