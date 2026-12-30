package com.edhome.desktop;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.ExecutionException;
import java.util.prefs.Preferences;

final class DesktopSuplaPanel extends JPanel {
    private static final String[] ROLES = {
        "Pompa ciepła · zasilanie", "Pompa ciepła · powrót",
        "Bufor · góra", "Bufor · dół",
        "Rozdzielacz 1 · zasilanie", "Rozdzielacz 1 · powrót",
        "Rozdzielacz 2 · zasilanie", "Rozdzielacz 2 · powrót"
    };
    private static final String[] DEFAULT_NAMES = {"Pompa ciepła", "Rozdzielacz 1", "Rozdzielacz 2"};
    private final String[] names = DEFAULT_NAMES.clone();
    private static final Duration MAX_AGE = Duration.ofMinutes(5);
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault());
    private static final Color EMPTY = new Color(150, 159, 170);
    private final Color surface, ink;
    private final Preferences prefs = Preferences.userNodeForPackage(DesktopSuplaPanel.class).node("supla-readonly");
    private final JTextField server = new JTextField(prefs.get("server", ""), 21);
    private final JPasswordField password = new JPasswordField(24);
    private final JLabel status = new JLabel("Podaj adres serwera i token tylko do odczytu.");
    private final JButton refresh = new JButton("Pobierz odczyty");
    private final JButton forget = new JButton("Rozłącz");
    private final JButton map = new JButton("Przypisz czujniki…");
    private final DefaultTableModel rows = new DefaultTableModel(new String[]{"Kanał", "Temperatura", "Łączność", "Stan wyjścia"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };
    private final Diagram diagram = new Diagram();
    private final javax.swing.Timer timer = new javax.swing.Timer(1000, e -> tick());
    private DesktopSuplaCloud.Snapshot snapshot;
    private String scope = "";
    private char[] token = new char[0];
    private long[] assignments = new long[ROLES.length];
    private long generation;
    private boolean busy;
    private boolean error;
    private boolean lastFresh;
    private Instant nextRefresh = Instant.MAX;

    DesktopSuplaPanel(Color background, Color surface, Color ink) {
        super(new BorderLayout(0, 10));
        this.surface = surface;
        this.ink = ink;
        for (int i = 0; i < names.length; i++) names[i] = prefs.get("name" + i, DEFAULT_NAMES[i]);
        setBackground(background);
        JPanel setup = new JPanel(new GridBagLayout());
        setup.setOpaque(false);
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = 0; c.gridy = 0; c.anchor = GridBagConstraints.WEST; c.insets = new Insets(3, 5, 3, 5);
        setup.add(label("Serwer HTTPS"), c); c.gridy++;
        setup.add(label("Token (tylko na czas pracy programu)"), c);
        c.gridx++; c.gridy = 0; c.weightx = 1; c.fill = GridBagConstraints.HORIZONTAL;
        setup.add(server, c); c.gridy++;
        setup.add(password, c);
        c.gridx++; c.gridy = 0; c.weightx = 0; c.fill = GridBagConstraints.NONE;
        setup.add(refresh, c); c.gridy++;
        setup.add(forget, c);
        status.setForeground(ink);
        c.gridx = 0; c.gridy++; c.gridwidth = 3; c.fill = GridBagConstraints.HORIZONTAL;
        setup.add(status, c);
        add(setup, BorderLayout.NORTH);

        JTabbedPane tabs = new JTabbedPane();
        JPanel boiler = new JPanel(new BorderLayout(0, 8));
        boiler.setBackground(surface);
        boiler.setBorder(new EmptyBorder(10, 10, 10, 10));
        JPanel toolbar = new JPanel(new FlowLayout(FlowLayout.LEADING, 8, 3));
        toolbar.setOpaque(false);
        toolbar.add(map);
        JButton rename = new JButton("Zmień nazwy…");
        rename.addActionListener(e -> rename());
        toolbar.add(rename);
        toolbar.add(label("Szary: brak świeżego odczytu. Kolory pokazują temperaturę, nie przepływ."));
        boiler.add(toolbar, BorderLayout.NORTH);
        JScrollPane diagramScroll = new JScrollPane(diagram);
        diagramScroll.setBorder(BorderFactory.createEmptyBorder());
        boiler.add(diagramScroll, BorderLayout.CENTER);
        tabs.addTab("Sterownia", boiler);
        JTable table = new JTable(rows);
        table.setBackground(surface); table.setForeground(ink);
        table.setRowHeight(26); table.setAutoCreateRowSorter(true);
        table.putClientProperty("html.disable", true);
        table.setDefaultRenderer(Object.class, new javax.swing.table.DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable t, Object value, boolean selected,
                    boolean focus, int row, int col) {
                putClientProperty("html.disable", true);
                return super.getTableCellRendererComponent(t, value, selected, focus, row, col);
            }
        });
        tabs.addTab("Kanały SUPLA", new JScrollPane(table));
        add(tabs, BorderLayout.CENTER);
        refresh.addActionListener(e -> connect());
        password.addActionListener(e -> connect());
        forget.addActionListener(e -> disconnect());
        map.addActionListener(e -> assign());
        render();
    }

    private JLabel label(String value) { JLabel l = new JLabel(value); l.setForeground(ink); return l; }
    @Override public void addNotify() { super.addNotify(); tick(); timer.start(); }
    @Override public void removeNotify() { timer.stop(); super.removeNotify(); }

    private void connect() {
        char[] input = password.getPassword();
        password.setText("");
        try {
            String address = DesktopSuplaCloud.server(server.getText());
            if (input.length > 0) {
                clear();
                scope = address;
                token = input;
                input = new char[0];
                for (int i = 0; i < assignments.length; i++)
                    assignments[i] = prefs.getLong(key(i), 0);
            } else if (!address.equals(scope) || token.length == 0) {
                clear();
                status.setText("Wpisz token SUPLA do odczytu kanałów (channels_r).");
                render();
                return;
            }
            server.setText(scope);
            fetch();
        } catch (IllegalArgumentException ex) { status.setText(ex.getMessage()); }
        finally { Arrays.fill(input, '\0'); }
    }

    private void clear() {
        ++generation;
        Arrays.fill(token, '\0');
        token = new char[0];
        snapshot = null;
        scope = "";
        busy = error = false;
        nextRefresh = Instant.MAX;
        assignments = new long[ROLES.length];
    }
    private void disconnect() {
        clear();
        password.setText("");
        status.setText("Rozłączono. Token usunięto z sesji.");
        render();
    }
    private void tick() {
        if (fresh() != lastFresh) render();
        if (!busy && Instant.now().isAfter(nextRefresh) && token.length > 0) fetch();
    }
    private void fetch() {
        if (busy) return;
        busy = true;
        String address = scope;
        char[] secret = token.clone();
        long request = ++generation;
        status.setText("Pobieranie odczytów…");
        render();
        new SwingWorker<DesktopSuplaCloud.Snapshot, Void>() {
            @Override protected DesktopSuplaCloud.Snapshot doInBackground() throws Exception {
                try { return DesktopSuplaCloud.fetch(address, secret); }
                finally { Arrays.fill(secret, '\0'); }
            }
            @Override protected void done() {
                if (request != generation) return;
                busy = false;
                nextRefresh = Instant.now().plusSeconds(60);
                try {
                    snapshot = get();
                    prefs.put("server", address);
                    error = false;
                    status.setText("Odczyt: " + CLOCK.format(snapshot.receivedAt()) + " · " + snapshot.channels().size()
                        + " kanałów · odświeżanie co minutę, gdy ta zakładka jest otwarta");
                } catch (Exception ex) {
                    error = true;
                    Throwable cause = ex instanceof ExecutionException ? ex.getCause() : ex;
                    String message = cause instanceof java.net.SocketTimeoutException ? "Przekroczono czas połączenia z SUPLA."
                        : cause instanceof IllegalArgumentException || cause.getClass() == java.io.IOException.class ? cause.getMessage()
                        : "Nie udało się połączyć z SUPLA.";
                    if (message != null && (message.contains("odrzuciła token") || cause instanceof IllegalArgumentException))
                        nextRefresh = Instant.MAX;
                    status.setText(message + (snapshot == null ? "" : " Ostatni odczyt " + CLOCK.format(snapshot.receivedAt()) + " nie jest aktualny."));
                }
                render();
            }
        }.execute();
    }

    private String key(int role) { return "p" + role + "-" + UUID.nameUUIDFromBytes(scope.getBytes(java.nio.charset.StandardCharsets.UTF_8)); }
    private String role(int i) {
        return switch (i) {
            case 0, 1 -> names[0] + (i == 0 ? " · zasilanie" : " · powrót");
            case 4, 5, 6, 7 -> names[i < 6 ? 1 : 2] + (i % 2 == 0 ? " · zasilanie" : " · powrót");
            default -> ROLES[i];
        };
    }

    private void rename() {
        JPanel form = new JPanel(new GridLayout(0, 2, 8, 6));
        JTextField[] fields = new JTextField[names.length];
        for (int i = 0; i < names.length; i++) {
            form.add(new JLabel(i == 0 ? "Źródło ciepła" : "Rozdzielacz " + i));
            fields[i] = new JTextField(names[i], 20);
            form.add(fields[i]);
        }
        if (JOptionPane.showConfirmDialog(this, form, "Nazwy w sterowni",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
        for (int i = 0; i < names.length; i++) {
            String name = fields[i].getText().strip();
            names[i] = name.isEmpty() ? DEFAULT_NAMES[i] : name.substring(0, Math.min(60, name.length()));
            prefs.put("name" + i, names[i]);
        }
        diagram.repaint();
    }

    private void assign() {
        if (snapshot == null) return;
        JPanel form = new JPanel(new GridLayout(0, 2, 8, 6));
        java.util.List<JComboBox<Object>> selectors = new ArrayList<>();
        for (int i = 0; i < ROLES.length; i++) {
            JLabel point = new JLabel(); point.putClientProperty("html.disable", true);
            point.setText(role(i)); form.add(point);
            JComboBox<Object> pick = new JComboBox<>();
            pick.setRenderer(new DefaultListCellRenderer() {
                @Override public Component getListCellRendererComponent(JList<?> list, Object value,
                        int index, boolean selected, boolean focus) {
                    putClientProperty("html.disable", true);
                    return super.getListCellRendererComponent(list, value, index, selected, focus);
                }
            });
            pick.addItem("Nieprzypisany");
            if (assignments[i] > 0) pick.addItem("Zapamiętany kanał #" + assignments[i] + " (brak odczytu)");
            if (assignments[i] > 0) pick.setSelectedIndex(1);
            for (var ch : snapshot.channels()) {
                if (ch.temperature() == null && ch.id() != assignments[i]) continue;
                pick.addItem(ch);
                if (ch.id() == assignments[i]) pick.setSelectedItem(ch);
            }
            selectors.add(pick);
            form.add(pick);
        }
        if (JOptionPane.showConfirmDialog(this, form, "Punkty pomiarowe sterowni",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
        for (int i = 0; i < assignments.length; i++) {
            JComboBox<Object> pick = selectors.get(i);
            if (pick.getSelectedItem() instanceof DesktopSuplaCloud.Channel channel) assignments[i] = channel.id();
            else if (pick.getSelectedIndex() == 0) assignments[i] = 0;
            prefs.putLong(key(i), assignments[i]);
        }
        diagram.repaint();
    }
    private boolean fresh() {
        return snapshot != null && !error && Duration.between(snapshot.receivedAt(), Instant.now()).compareTo(MAX_AGE) < 0;
    }
    private Double temp(int point) {
        if (!fresh()) return null;
        for (var ch : snapshot.channels()) if (ch.id() == assignments[point]) return ch.visibleTemperature();
        return null;
    }
    private static String degrees(Double t) { return t == null ? "—" : String.format(Locale.forLanguageTag("pl"), "%.1f °C", t); }
    private void render() {
        lastFresh = fresh();
        refresh.setEnabled(!busy);
        forget.setEnabled(busy || token.length > 0);
        map.setEnabled(snapshot != null && !snapshot.channels().isEmpty());
        rows.setRowCount(0);
        if (snapshot != null) for (var ch : snapshot.channels()) {
            boolean online = lastFresh && !Boolean.FALSE.equals(ch.connected());
            rows.addRow(new Object[]{ch.toString(), degrees(online ? ch.temperature() : null),
                !lastFresh ? "Nieaktualne" : Boolean.FALSE.equals(ch.connected()) ? "Offline"
                : Boolean.TRUE.equals(ch.connected()) ? "Online" : "Brak statusu",
                online && ch.on() != null ? (ch.on() ? "Włączone" : "Wyłączone") : "—"});
        }
        diagram.repaint();
    }

    private final class Diagram extends JPanel {
        @Override public Dimension getPreferredSize() { return new Dimension(720, 340); }
        @Override protected void paintComponent(Graphics graphics) {
            super.paintComponent(graphics);
            Graphics2D g = (Graphics2D) graphics.create();
            g.setColor(surface);
            g.fillRect(0, 0, getWidth(), getHeight());
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            double scale = Math.min(getWidth() / 720d, getHeight() / 340d);
            g.translate((getWidth() - 720 * scale) / 2, (getHeight() - 340 * scale) / 2);
            g.scale(scale, scale);
            g.setFont(getFont().deriveFont(Font.BOLD, 14f));
            pipe(g, 4, 192, 95, 303, 95); pipe(g, 5, 192, 133, 303, 133);
            pipe(g, 6, 192, 211, 303, 211); pipe(g, 7, 192, 249, 303, 249);
            pipe(g, 0, 419, 151, 528, 151); pipe(g, 1, 419, 189, 528, 189);
            box(g, names[1], 37, 65, 155, 94, 4, 5);
            box(g, names[2], 37, 181, 155, 94, 6, 7);
            box(g, "Bufor · 120 l", 303, 92, 116, 155, 2, 3);
            box(g, names[0], 528, 121, 155, 94, 0, 1);
            g.setColor(ink);
            g.drawString("Pomiary z SUPLA · schemat poglądowy · bez sterowania", 37, 312);
            g.dispose();
        }
        private void box(Graphics2D g, String title, int x, int y, int w, int h, int a, int b) {
            g.setColor(surface); g.fillRoundRect(x, y, w, h, 16, 16);
            g.setStroke(new BasicStroke(1.3f)); g.setColor(EMPTY); g.drawRoundRect(x, y, w, h, 16, 16);
            g.setColor(ink);
            String shown = title;
            while (g.getFontMetrics().stringWidth(shown) > w - 24 && shown.length() > 2)
                shown = shown.substring(0, shown.length() - (shown.endsWith("…") ? 2 : 1)) + "…";
            g.drawString(shown, x + 12, y + 22);
            g.setColor(color(temp(a))); g.drawString(degrees(temp(a)), x + 12, y + 48);
            g.setColor(color(temp(b))); g.drawString(degrees(temp(b)), x + 12, y + h - 15);
        }
        private void pipe(Graphics2D g, int point, int x1, int y1, int x2, int y2) {
            g.setStroke(new BasicStroke(8, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.setColor(color(temp(point))); g.drawLine(x1, y1, x2, y2);
        }
    }

    private static Color color(Double temp) {
        if (temp == null) return EMPTY;
        float frac = (float) Math.max(0, Math.min(1, (temp - 15) / 30));
        return Color.getHSBColor(.59f * (1 - frac), .55f, .97f);
    }
}
