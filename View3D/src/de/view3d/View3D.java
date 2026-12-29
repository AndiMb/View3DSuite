/*
 *  This program developed in Java is based on the netbeans platform and is used
 *  to design and to analyse composite structures by means of analytical and 
 *  numerical methods.
 * 
 *  Further information can be found here:
 *  http://www.elamx.de
 *    
 *  Copyright (C) 2021 Technische Universität Dresden - Andreas Hauffe
 * 
 *  This file is part of eLamX².
 *
 *  eLamX² is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 *
 *  eLamX² is distributed in the hope that it will be useful,
 *  but WITHOUT ANY WARRANTY; without even the implied warranty of
 *  MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *  GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License
 *  along with eLamX².  If not, see <http://www.gnu.org/licenses/>.
 */
package de.view3d;

import de.view3d.render.SceneRenderer;
import de.view3d.scene.ColorRGBA;
import de.view3d.scene.Label;
import de.view3d.scene.Line;
import de.view3d.scene.Mesh;
import de.view3d.scene.Node;
import de.view3d.scene.Point;
import de.view3d.scene.Solid;
import de.view3d.scene.Spatial;
import de.view3d.scene.Transform;
import de.view3d.scene.Vector3;
import de.view3d.utilities.MultiBorderLayout;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.EventQueue;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.event.HierarchyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.font.TextAttribute;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.beans.PropertyChangeListener;
import java.io.File;
import java.io.IOException;
import java.io.Writer;
import java.text.AttributedString;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.imageio.ImageIO;
import javax.swing.AbstractButton;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JToggleButton;
import javax.swing.JToolBar;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import org.openide.util.Exceptions;
import org.openide.util.ImageUtilities;
import org.openide.util.NbBundle;

/**
 * Drehbare 3D-Ansicht.
 * <p>
 * Linke Maustaste dreht, rechte verschiebt, mittlere und das Mausrad zoomen.
 * Alle Methoden sind auf dem Event Dispatch Thread aufzurufen. Gezeichnet wird
 * nur, wenn sich etwas geändert hat; es gibt keinen eigenen Render-Thread.
 * Beliebig viele Ansichten können gleichzeitig sichtbar sein. Verborgene (z. B.
 * in nicht gewählten Tabs) belegen keinen Bildspeicher.
 *
 * @author Andreas Hauffe
 */
public class View3D extends JPanel {

    /** Überstand der Achsen über die Geometrie. */
    private static final double MARGIN = 0.1;
    private static final double LABEL_DISTANCE = 0.02;
    private static final double ARROW_HEIGHT = 0.025;
    private static final double ARROW_RADIUS = 0.0075;
    private static final int POINT_SIZE = 5;
    private static final int LABEL_SIZE = 20;
    private static final int HUD_OFFSET = 10;
    /** Anteil des Fensters, den die eingepasste Szene ausfüllt. */
    private static final double FILL = 0.92;
    /** Ab dieser Zeichendauer wird beim Bewegen ohne Kantenglättung gezeichnet. */
    private static final long SMOOTH_LIMIT_NANOS = 30_000_000L;
    private static final Dimension DEFAULT_SIZE = new Dimension(800, 600);

    /** Gemeinsam für alle Ansichten, damit nur einmal Puffer nötig sind; gezeichnet wird immer auf dem EDT. */
    private static final SceneRenderer RENDERER = new SceneRenderer();

    private final Canvas canvas = new Canvas();

    private final AttributedString[] axisLabels;
    private final boolean wireframeAllowed;
    private boolean showWireframe;

    private List<? extends Spatial> shapes = List.of();
    private final List<Vector3> points = new ArrayList<>();
    private final Map<AdditionalGeometryButton, Spatial> additionalGeometry = new LinkedHashMap<>();
    private double shapeScale = 1.0;
    private double zScale = 1.0;
    private Bounds bounds = Bounds.DEFAULT;

    private Transform rotation;
    /** Bildpunkte je Längeneinheit. */
    private double zoom = 1.0;
    private double panX = 0.0;
    private double panY = 0.0;
    /** Ansicht folgt der Fenstergröße, bis sie von Hand verändert wird. */
    private boolean fitted = true;

    private BufferedImage hud = null;
    private boolean showHud = false;

    public View3D() {
        this(new AttributedString("x"), new AttributedString("y"), new AttributedString("z"), false);
    }

    @SuppressWarnings("this-escape")
    public View3D(AttributedString xLabel, AttributedString yLabel, AttributedString zLabel, boolean allowSwitchNet) {
        this.wireframeAllowed = allowSwitchNet;
        this.showWireframe = allowSwitchNet;
        this.axisLabels = new AttributedString[]{xLabel, yLabel, zLabel};
        for (AttributedString label : axisLabels) {
            label.addAttribute(TextAttribute.SIZE, LABEL_SIZE);
            label.addAttribute(TextAttribute.FAMILY, Font.SANS_SERIF);
        }

        setLayout(new MultiBorderLayout());
        add(createButtonBar(), BorderLayout.WEST);
        add(canvas, BorderLayout.CENTER);
        viewDiagonal();
    }

    public void addAdditionalButtonBar(JToolBar toolBar) {
        toolBar.setOrientation(JToolBar.VERTICAL);
        add(toolBar, BorderLayout.WEST);
    }

    private JToolBar createButtonBar() {
        JToolBar bar = new JToolBar(JToolBar.VERTICAL);
        bar.add(configure(new JButton(), "x-y.png", "xyButton.tip", this::viewXYPlane));
        bar.add(configure(new JButton(), "x-z.png", "xzButton.tip", this::viewXZPlane));
        bar.add(configure(new JButton(), "y-z.png", "yzButton.tip", this::viewYZPlane));
        bar.add(configure(new JButton(), "diag.png", "diagButton.tip", this::viewDiagonal));
        bar.add(configure(new JButton(), "fit.png", "fitViewButton.tip", this::fitView));
        if (wireframeAllowed) {
            JToggleButton netButton = new JToggleButton();
            netButton.setSelected(showWireframe);
            bar.add(configure(netButton, "net.png", "netButton.tip", () -> {
                showWireframe = netButton.isSelected();
                canvas.changed();
            }));
        }
        return bar;
    }

    private static AbstractButton configure(AbstractButton button, String icon, String tip, Runnable action) {
        button.setMargin(new Insets(0, 0, 0, 0));
        button.setIcon(ImageUtilities.loadImageIcon("de/view3d/resources/" + icon, false));
        button.setToolTipText(NbBundle.getMessage(View3D.class, tip));
        button.addActionListener(e -> action.run());
        return button;
    }

    // ---- Inhalt -----------------------------------------------------------

    /**
     * @param shapes Geometrie
     * @param scale Maßstab der Geometrie
     */
    public void setShape3D(List<? extends Spatial> shapes, double scale) {
        this.shapes = List.copyOf(shapes);
        this.shapeScale = scale;
        this.zScale = 1.0;
        contentChanged();
    }

    /**
     * @param scale zusätzlicher Maßstab der Geometrie in z-Richtung
     */
    public void setZScale(double scale) {
        this.zScale = scale;
        contentChanged();
    }

    public void addPoints(Collection<Vector3> points) {
        this.points.addAll(points);
        canvas.changed();
    }

    public void setPoints(Collection<Vector3> points) {
        this.points.clear();
        addPoints(points);
    }

    private void contentChanged() {
        boolean wasEmpty = bounds == Bounds.DEFAULT;
        bounds = Bounds.of(shapes, geometryTransform());
        if (wasEmpty && fitted) {
            fitView();
        }
        canvas.changed();
    }

    private Transform geometryTransform() {
        return Transform.scale(shapeScale, shapeScale, shapeScale * zScale);
    }

    private Node createScene() {
        Node scene = new Node();
        Node geometry = new Node();
        geometry.setTransform(geometryTransform());
        for (Spatial s : shapes) {
            geometry.attachChild(s);
            if (showWireframe && s instanceof Mesh m && !m.isWireframe()) {
                geometry.attachChild(m.asWireframe());
            }
        }
        scene.attachChild(geometry);

        Node additional = new Node();
        additional.setTransform(Transform.scale(shapeScale));
        additionalGeometry.forEach((button, geo) -> {
            if (button.isSelected() && geo != null) {
                additional.attachChild(geo);
            }
        });
        scene.attachChild(additional);

        for (Vector3 p : points) {
            scene.attachChild(new Point(p, ColorRGBA.BLACK, POINT_SIZE));
        }

        double d = LABEL_DISTANCE;
        double x = bounds.xmax + MARGIN, y = bounds.ymax + MARGIN, z = bounds.zmax + MARGIN;
        axis(scene, new Vector3(bounds.xmin - MARGIN, 0, 0), new Vector3(x, 0, 0), 
                Transform.axes(new Vector3(0, 1, 0), new Vector3(1, 0, 0), new Vector3(0, 0, 1), Vector3.ZERO));
        axis(scene, new Vector3(0, bounds.ymin - MARGIN, 0), new Vector3(0, y, 0), Transform.IDENTITY);
        axis(scene, new Vector3(0, 0, bounds.zmin - MARGIN), new Vector3(0, 0, z), Transform.rotationX(Math.PI / 2.0));
        scene.attachChild(new Label(axisLabels[0], Color.BLACK, new Vector3(x, d, d)));
        scene.attachChild(new Label(axisLabels[1], Color.BLACK, new Vector3(d, y, d)));
        scene.attachChild(new Label(axisLabels[2], Color.BLACK, new Vector3(d, d, z)));
        return scene;
    }

    private static void axis(Node scene, Vector3 from, Vector3 to, Transform direction) {
        scene.attachChild(new Line(List.of(from, to), ColorRGBA.BLACK, 1.0f));
        Node tip = new Node();
        tip.setTransform(Transform.translation(to.x(), to.y(), to.z()).multiply(direction));
        tip.attachChild(new Solid(15)
                .frustum(-ARROW_HEIGHT / 2.0, 0.0, -ARROW_HEIGHT / 2.0, ARROW_RADIUS)
                .frustum(-ARROW_HEIGHT / 2.0, ARROW_RADIUS, ARROW_HEIGHT / 2.0, 0.0)
                .build(ColorRGBA.BLACK));
        scene.attachChild(tip);
    }

    // ---- Blickrichtung ----------------------------------------------------

    public final void viewXYPlane() {
        view(Transform.IDENTITY);
    }

    public final void viewXZPlane() {
        view(Transform.rotationX(-Math.PI / 2.0));
    }

    public final void viewYZPlane() {
        view(Transform.rotationY(-Math.PI / 2.0).multiply(Transform.rotationX(-Math.PI / 2.0)));
    }

    public final void viewDiagonal() {
        view(Transform.rotationX(Math.PI / 8.0)
                .multiply(Transform.rotationY(-3.0 * Math.PI / 4.0))
                .multiply(Transform.rotationX(-Math.PI / 2.0)));
    }

    private void view(Transform rotation) {
        this.rotation = rotation;
        fitView();
    }

    /**
     * Geometrie und Achsen vollständig und mittig zeigen.
     */
    public final void fitView() {
        fitted = true;
        fit(canvas.viewSize());
        canvas.changed();
    }

    private void fit(Dimension size) {
        double xmin = Double.POSITIVE_INFINITY, xmax = Double.NEGATIVE_INFINITY;
        double ymin = Double.POSITIVE_INFINITY, ymax = Double.NEGATIVE_INFINITY;
        for (Vector3 corner : bounds.outline(MARGIN + ARROW_HEIGHT)) {
            Vector3 p = rotation.apply(corner);
            xmin = Math.min(xmin, p.x());
            xmax = Math.max(xmax, p.x());
            ymin = Math.min(ymin, p.y());
            ymax = Math.max(ymax, p.y());
        }
        double w = xmax - xmin, h = ymax - ymin;
        zoom = FILL * Math.min(size.width / w, size.height / h);
        panX = -zoom * (xmax + xmin) / 2.0;
        panY = zoom * (ymax + ymin) / 2.0;
    }

    private void zoomBy(double factor) {
        fitted = false;
        zoom *= factor;
        panX *= factor;
        panY *= factor;
        canvas.moved();
    }

    // ---- Legende, Ausgabe -------------------------------------------------

    /**
     * @param image Legende, wird links oben über die Ansicht gelegt
     */
    public void setHUDImage(BufferedImage image) {
        hud = image;
        canvas.repaint();
    }

    public boolean isShowHud() {
        return showHud;
    }

    public void setShowHud(boolean showHud) {
        this.showHud = showHud;
        canvas.repaint();
    }

    private void paintHud(Graphics g) {
        if (hud != null && showHud) {
            g.drawImage(hud, HUD_OFFSET, HUD_OFFSET, null);
        }
    }

    private BufferedImage renderImage(Dimension size, double pixelScale, int samples) {
        Transform toScreen = Transform.translation((size.width / 2.0 + panX) * pixelScale, (size.height / 2.0 + panY) * pixelScale, 0.0)
                .multiply(Transform.scale(zoom * pixelScale, -zoom * pixelScale, zoom * pixelScale))
                .multiply(rotation);
        View3DProperties properties = View3DProperties.getDefault();
        return RENDERER.render(createScene(), toScreen,
                Math.max(1, (int) Math.ceil(size.width * pixelScale)), Math.max(1, (int) Math.ceil(size.height * pixelScale)),
                samples, pixelScale, properties.getColor1(), properties.getColor2());
    }

    /**
     * Speichert die Ansicht samt eingeblendeter Legende in doppelter Auflösung.
     */
    public void saveScreenshot(File file, String fileFormat) {
        double scale = 2.0;
        BufferedImage image = renderImage(canvas.viewSize(), scale, 2);
        Graphics2D g = image.createGraphics();
        g.scale(scale, scale);
        paintHud(g);
        g.dispose();
        try {
            if (!ImageIO.write(image, fileFormat, file)) {
                throw new IOException("Unbekanntes Bildformat: " + fileFormat);
            }
        } catch (IOException ex) {
            Exceptions.printStackTrace(ex);
        }
    }

    /**
     * Schreibt die Vierecke der Geometrie als VTK-Datei.
     */
    public void exportQuadArrays(Writer out) throws IOException {
        List<float[]> quads = new ArrayList<>();
        int count = 0;
        for (Spatial s : shapes) {
            if (s instanceof Mesh m) {
                quads.add(m.getVertices());
                count += m.getVertexCount();
            }
        }
        if (count == 0) {
            return;
        }

        StringBuilder sb = new StringBuilder();
        sb.append("# vtk DataFile Version 4.0\neLamX2\nASCII\nDATASET UNSTRUCTURED_GRID\n");
        sb.append("POINTS ").append(count).append(" double\n");
        for (float[] v : quads) {
            for (int i = 0; i < v.length; i += 3) {
                sb.append(v[i]).append(' ').append(v[i + 1]).append(' ').append(v[i + 2]).append('\n');
            }
        }
        int cells = count / 4;
        sb.append("CELLS ").append(cells).append(' ').append(cells * 5).append('\n');
        for (int i = 0; i < count; i += 4) {
            sb.append("4 ").append(i).append(' ').append(i + 1).append(' ').append(i + 2).append(' ').append(i + 3).append('\n');
        }
        sb.append("CELL_TYPES ").append(cells).append('\n');
        sb.append("9\n".repeat(cells));
        out.append(sb);
    }

    /**
     * Zeichenfläche: hält das zuletzt berechnete Bild und verarbeitet die Maus.
     */
    private class Canvas extends JComponent {

        private static final double DEGREES_PER_PIXEL = 0.3;

        private BufferedImage image;
        /** Größe der Zeichenfläche, für die das Bild gilt. */
        private Dimension imageSize;
        private double imageScale;
        private boolean draft = false;
        private long smoothNanos = 0L;
        /** Zeichnet nach dem Ende einer Bewegung mit Kantenglättung nach. */
        private final Timer refine = new Timer(150, e -> changed());
        /** Hintergrundfarben gelten für alle Ansichten. */
        private final PropertyChangeListener settings = e -> {
            if (!View3DProperties.PROP_NETQUALITY.equals(e.getPropertyName())) {
                changed();
            }
        };

        Canvas() {
            setOpaque(true);
            refine.setRepeats(false);
            addHierarchyListener(e -> {
                if ((e.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0) {
                    showingChanged();
                }
            });
            MouseAdapter mouse = new MouseAdapter() {
                private int x;
                private int y;

                @Override
                public void mousePressed(MouseEvent e) {
                    x = e.getX();
                    y = e.getY();
                }

                @Override
                public void mouseDragged(MouseEvent e) {
                    int dx = e.getX() - x;
                    int dy = e.getY() - y;
                    x = e.getX();
                    y = e.getY();
                    if (SwingUtilities.isLeftMouseButton(e)) {
                        rotation = Transform.rotationX(Math.toRadians(DEGREES_PER_PIXEL * dy))
                                .multiply(Transform.rotationY(Math.toRadians(DEGREES_PER_PIXEL * dx)))
                                .multiply(rotation);
                        fitted = false;
                        moved();
                    } else if (SwingUtilities.isMiddleMouseButton(e)) {
                        zoomBy(Math.exp(-0.01 * dy));
                    } else if (SwingUtilities.isRightMouseButton(e)) {
                        panX += dx;
                        panY += dy;
                        fitted = false;
                        moved();
                    }
                }

                @Override
                public void mouseWheelMoved(MouseWheelEvent e) {
                    zoomBy(Math.pow(1.1, e.getPreciseWheelRotation()));
                }
            };
            addMouseListener(mouse);
            addMouseMotionListener(mouse);
            addMouseWheelListener(mouse);
        }

        private void showingChanged() {
            View3DProperties.getDefault().removePropertyChangeListener(settings);
            refine.stop();
            if (isShowing()) {
                View3DProperties.getDefault().addPropertyChangeListener(settings);
            }
            changed();
        }

        Dimension viewSize() {
            return getWidth() > 0 && getHeight() > 0 ? getSize() : DEFAULT_SIZE;
        }

        void changed() {
            assert EventQueue.isDispatchThread();
            draft = false;
            image = null;
            repaint();
        }

        void moved() {
            draft = smoothNanos > SMOOTH_LIMIT_NANOS;
            image = null;
            repaint();
            if (draft) {
                refine.restart();
            }
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            AffineTransform device = g2.getTransform();
            double scale = Math.max(1.0, device.getScaleX());
            if (image == null || imageScale != scale || !getSize().equals(imageSize)) {
                imageSize = getSize();
                if (fitted) {
                    fit(imageSize);
                }
                long start = System.nanoTime();
                image = renderImage(imageSize, scale, draft ? 1 : 2);
                imageScale = scale;
                if (!draft) {
                    smoothNanos = System.nanoTime() - start;
                }
            }
            g2.scale(1.0 / scale, 1.0 / scale);
            g2.drawImage(image, 0, 0, null);
            g2.scale(scale, scale);
            paintHud(g2);
            g2.dispose();
        }
    }

    private record Bounds(double xmin, double ymin, double zmin, double xmax, double ymax, double zmax) {

        static final Bounds DEFAULT = new Bounds(-1.0, -1.0, -1.0, 1.0, 1.0, 1.0);

        static Bounds of(List<? extends Spatial> shapes, Transform t) {
            double[] b = {Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY,
                Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY};
            for (Spatial s : shapes) {
                switch (s) {
                    case Mesh m -> {
                        float[] v = m.getVertices();
                        for (int i = 0; i < v.length; i += 3) {
                            include(b, t.apply(v[i], v[i + 1], v[i + 2]));
                        }
                    }
                    case Line l -> l.points().forEach(p -> include(b, t.apply(p)));
                    case Point p -> include(b, t.apply(p.position()));
                    default -> {
                    }
                }
            }
            if (!(b[0] <= b[3]) || (b[0] == b[3] && b[1] == b[4] && b[2] == b[5])) {
                return DEFAULT;
            }
            return new Bounds(b[0], b[1], b[2], b[3], b[4], b[5]);
        }

        private static void include(double[] b, Vector3 p) {
            if (!Double.isFinite(p.x() + p.y() + p.z())) {
                return;
            }
            b[0] = Math.min(b[0], p.x());
            b[1] = Math.min(b[1], p.y());
            b[2] = Math.min(b[2], p.z());
            b[3] = Math.max(b[3], p.x());
            b[4] = Math.max(b[4], p.y());
            b[5] = Math.max(b[5], p.z());
        }

        /**
         * @return Ecken der Geometrie und Enden der Achsen
         */
        List<Vector3> outline(double margin) {
            List<Vector3> list = new ArrayList<>(14);
            for (double x : new double[]{xmin, xmax}) {
                for (double y : new double[]{ymin, ymax}) {
                    for (double z : new double[]{zmin, zmax}) {
                        list.add(new Vector3(x, y, z));
                    }
                }
            }
            list.add(new Vector3(xmin - margin, 0, 0));
            list.add(new Vector3(xmax + margin, 0, 0));
            list.add(new Vector3(0, ymin - margin, 0));
            list.add(new Vector3(0, ymax + margin, 0));
            list.add(new Vector3(0, 0, zmin - margin));
            list.add(new Vector3(0, 0, zmax + margin));
            return list;
        }
    }

    /**
     * Schaltet zusätzliche Geometrie (z. B. Lasten) ein und aus.
     */
    public static class AdditionalGeometryButton extends JToggleButton {

        private final View3D view;

        @SuppressWarnings("this-escape")
        public AdditionalGeometryButton(View3D view) {
            this.view = view;
            addActionListener(e -> view.canvas.changed());
            setEnabled(false);
        }

        public void setGeo(Spatial geo) {
            view.additionalGeometry.put(this, geo);
            setEnabled(geo != null);
            view.canvas.changed();
        }
    }
}
