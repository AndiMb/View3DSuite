/*
 *  This program developed in Java is based on the netbeans platform and is used
 *  to design and to analyse composite structures by means of analytical and 
 *  numerical methods.
 * 
 *  Further information can be found here:
 *  http://www.elamx.de
 *    
 *  Copyright (C) 2026 Technische Universität Dresden - Andreas Hauffe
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
package de.view3d.render;

import de.view3d.scene.ColorRGBA;
import de.view3d.scene.Label;
import de.view3d.scene.Line;
import de.view3d.scene.Mesh;
import de.view3d.scene.Node;
import de.view3d.scene.Point;
import de.view3d.scene.Spatial;
import de.view3d.scene.Transform;
import de.view3d.scene.Vector3;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.font.TextLayout;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.IntConsumer;
import java.util.stream.IntStream;

/**
 * Zeichnet eine Szene ohne OpenGL in ein Bild (Parallelprojektion, Tiefenpuffer).
 * <p>
 * Reihenfolge: undurchsichtige Flächen, Punkte und Linien, danach durchsichtige
 * Flächen von hinten nach vorn, zuletzt Beschriftungen. Das Bild wird in
 * waagerechte Streifen geteilt, die unabhängig voneinander gezeichnet werden.
 * Große Bilder entstehen in mehreren Abschnitten nacheinander, damit der
 * Speicherbedarf der Puffer begrenzt bleibt.
 * <p>
 * Bildschirmkoordinaten: x nach rechts, y nach unten, z zum Betrachter, alle in
 * Bildpunkten. Nicht threadsicher.
 */
public final class SceneRenderer {

    /** Richtung zur Lichtquelle in Bildschirmkoordinaten. */
    private static final Vector3 LIGHT = new Vector3(-0.1, 0.1, 1.0).normalize();
    private static final double AMBIENT = 0.25;
    private static final double DIFFUSE = 0.75;

    /** Unterteilung eines Bildpunktes beim Füllen, damit gemeinsame Kanten exakt sind. */
    private static final int SUB = 256;
    /** Größte Koordinate, für die die Kantenrechnung sicher in long passt. */
    private static final float LIMIT = 1 << 20;

    /** Größe der Puffer (je 4 Byte für Farbe und Tiefe). */
    private static final int MAX_BUFFER = 1 << 22;

    private int width;
    private int height;
    /** Oberste Zeile des Abschnitts, den die Puffer gerade enthalten. */
    private int origin;
    private int[] color = new int[0];
    private float[] depth = new float[0];
    private float unit;

    private final List<Quads> opaque = new ArrayList<>();
    private final List<Quads> transparent = new ArrayList<>();
    private final List<Quads> wireframes = new ArrayList<>();
    private final List<Stroke> strokes = new ArrayList<>();
    private final List<Dot> dots = new ArrayList<>();
    private final List<Text> texts = new ArrayList<>();

    /** Vierecke eines Netzes in Bildschirmkoordinaten, Farben von 0 bis 255. */
    private record Quads(float[] x, float[] y, float[] z, float[] rgb, float alpha) {
    }

    private record Stroke(Vector3 a, Vector3 b, int rgb, float alpha, float width) {
    }

    private record Dot(Vector3 p, int rgb, float alpha, float radius) {
    }

    private record Text(Label label, Vector3 p) {
    }

    /**
     * @param scene Szene
     * @param toScreen Abbildung der Szene auf Bildpunkte des Ergebnisses
     * @param w Breite des Ergebnisses
     * @param h Höhe des Ergebnisses
     * @param samples Abtastung je Bildpunkt und Richtung (1: schnell, 2: Kantenglättung)
     * @param pixelScale Bildpunkte je logischem Punkt (HiDPI), für Linien und Schrift
     * @param top Hintergrundfarbe oben
     * @param bottom Hintergrundfarbe unten
     */
    public BufferedImage render(Node scene, Transform toScreen, int w, int h, int samples, double pixelScale, Color top, Color bottom) {
        width = w * samples;
        height = h * samples;
        unit = (float) (pixelScale * samples);
        int sectionHeight = Math.min(height, Math.max(1, MAX_BUFFER / width / samples) * samples);
        if (color.length < width * sectionHeight) {
            color = new int[width * sectionHeight];
            depth = new float[width * sectionHeight];
        }

        try {
            collect(scene, Transform.scale(samples).multiply(toScreen));
            long[] order = sortTransparent();
            BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
            int[] target = ((DataBufferInt) image.getRaster().getDataBuffer()).getData();
            for (origin = 0; origin < height; origin += sectionHeight) {
                int rows = Math.min(sectionHeight, height - origin);
                int bands = Math.min(rows, 4 * Runtime.getRuntime().availableProcessors());
                parallel(bands, band -> drawBand(origin + (int) ((long) rows * band / bands),
                        origin + (int) ((long) rows * (band + 1) / bands), order, top, bottom));
                resolve(target, w, rows / samples, samples);
            }
            drawTexts(image, samples, pixelScale);
            return image;
        } finally {
            opaque.clear();
            transparent.clear();
            wireframes.clear();
            strokes.clear();
            dots.clear();
            texts.clear();
        }
    }

    private static void parallel(int n, IntConsumer task) {
        IntStream.range(0, n).parallel().forEach(task);
    }

    // ---- Szene in Bildschirmkoordinaten umrechnen -------------------------

    private void collect(Spatial s, Transform t) {
        switch (s) {
            case Node n -> {
                Transform child = t.multiply(n.getTransform());
                for (Spatial c : n.getChildren()) {
                    collect(c, child);
                }
            }
            case Mesh m -> {
                Quads q = project(m, t);
                if (m.isWireframe()) {
                    wireframes.add(q);
                } else if (q.alpha >= 0.999f) {
                    opaque.add(q);
                } else if (q.alpha > 0.0f) {
                    transparent.add(q);
                }
            }
            case Line l -> {
                for (int i = 1; i < l.points().size(); i++) {
                    strokes.add(new Stroke(t.apply(l.points().get(i - 1)), t.apply(l.points().get(i)),
                            rgb(l.color()), l.color().alpha(), l.width() * unit));
                }
            }
            case Point p ->
                dots.add(new Dot(t.apply(p.position()), rgb(p.color()), p.color().alpha(), 0.5f * p.size() * unit));
            case Label l ->
                texts.add(new Text(l, t.apply(l.position())));
        }
    }

    private static Quads project(Mesh m, Transform t) {
        float[] v = m.getVertices();
        float[] normals = m.isWireframe() ? null : m.getNormals();
        float[] colors = m.getColors();
        ColorRGBA c = m.getColor();
        Transform nt = t.forNormals();
        int n = m.getVertexCount();
        Quads q = new Quads(new float[n], new float[n], new float[n], new float[3 * n], c.alpha());

        int chunk = 4096;
        parallel((n + chunk - 1) / chunk, part -> {
            for (int i = part * chunk; i < Math.min(n, (part + 1) * chunk); i++) {
                Vector3 p = t.apply(v[3 * i], v[3 * i + 1], v[3 * i + 2]);
                q.x[i] = (float) p.x();
                q.y[i] = (float) p.y();
                q.z[i] = (float) p.z();

                float light = 255.0f;
                if (normals != null) {
                    // Beide Seiten beleuchten, die Umlaufrichtung der Netze ist nicht einheitlich
                    double cos = Math.abs(nt.apply(normals[3 * i], normals[3 * i + 1], normals[3 * i + 2]).normalize().dot(LIGHT));
                    light *= (float) (Double.isNaN(cos) ? 1.0 : AMBIENT + DIFFUSE * cos);
                }
                q.rgb[3 * i] = light * (colors == null ? c.red() : colors[3 * i]);
                q.rgb[3 * i + 1] = light * (colors == null ? c.green() : colors[3 * i + 1]);
                q.rgb[3 * i + 2] = light * (colors == null ? c.blue() : colors[3 * i + 2]);
            }
        });
        return q;
    }

    private static int rgb(ColorRGBA c) {
        return pack(255.0f * c.red(), 255.0f * c.green(), 255.0f * c.blue());
    }

    private static int pack(float r, float g, float b) {
        return clamp(r) << 16 | clamp(g) << 8 | clamp(b);
    }

    private static int clamp(float v) {
        return Math.max(0, Math.min(255, (int) (v + 0.5f)));
    }

    /**
     * @return durchsichtige Vierecke von hinten nach vorn: Tiefe (obere 32 Bit),
     * laufende Nummer über alle Netze (untere 32 Bit)
     */
    private long[] sortTransparent() {
        int n = 0;
        for (Quads q : transparent) {
            n += q.x.length / 4;
        }
        long[] order = new long[n];
        int k = 0;
        for (Quads q : transparent) {
            for (int i = 0; i < q.x.length; i += 4) {
                float mean = 0.25f * (q.z[i] + q.z[i + 1] + q.z[i + 2] + q.z[i + 3]);
                // Bitmuster so umformen, dass der Vergleich als int der Reihenfolge der Werte entspricht
                int bits = Float.floatToIntBits(mean);
                order[k] = (long) (bits ^ (bits >> 31 & 0x7FFFFFFF)) << 32 | k;
                k++;
            }
        }
        Arrays.parallelSort(order);
        return order;
    }

    // ---- Zeichnen eines Streifens -----------------------------------------

    private void drawBand(int y0, int y1, long[] order, Color top, Color bottom) {
        for (int y = y0; y < y1; y++) {
            float f = height == 1 ? 0.0f : y / (height - 1.0f);
            Arrays.fill(color, (y - origin) * width, (y - origin + 1) * width, pack(
                    top.getRed() + f * (bottom.getRed() - top.getRed()),
                    top.getGreen() + f * (bottom.getGreen() - top.getGreen()),
                    top.getBlue() + f * (bottom.getBlue() - top.getBlue())));
        }
        Arrays.fill(depth, (y0 - origin) * width, (y1 - origin) * width, Float.NEGATIVE_INFINITY);

        for (Quads q : opaque) {
            for (int i = 0; i < q.x.length; i += 4) {
                quad(q, i, y0, y1, false);
            }
        }
        for (Dot d : dots) {
            dot(d, y0, y1);
        }
        for (Stroke s : strokes) {
            line(s.a.x(), s.a.y(), s.a.z(), s.b.x(), s.b.y(), s.b.z(), s.rgb, s.alpha, s.width, y0, y1);
        }
        for (Quads q : wireframes) {
            for (int i = 0; i < q.x.length; i += 4) {
                for (int e = 0; e < 4; e++) {
                    int a = i + e;
                    int b = i + (e + 1) % 4;
                    if (Math.max(q.y[a], q.y[b]) + unit >= y0 && Math.min(q.y[a], q.y[b]) - unit <= y1) {
                        line(q.x[a], q.y[a], q.z[a], q.x[b], q.y[b], q.z[b],
                                pack(q.rgb[3 * a], q.rgb[3 * a + 1], q.rgb[3 * a + 2]), q.alpha, 0.5f * unit, y0, y1);
                    }
                }
            }
        }

        int[] first = new int[transparent.size() + 1];
        for (int i = 0; i < transparent.size(); i++) {
            first[i + 1] = first[i] + transparent.get(i).x.length / 4;
        }
        for (long o : order) {
            int k = (int) o;
            int b = 0;
            while (k >= first[b + 1]) {
                b++;
            }
            quad(transparent.get(b), 4 * (k - first[b]), y0, y1, true);
        }
    }

    private void quad(Quads q, int i, int y0, int y1, boolean blend) {
        float ymin = Math.min(Math.min(q.y[i], q.y[i + 1]), Math.min(q.y[i + 2], q.y[i + 3]));
        float ymax = Math.max(Math.max(q.y[i], q.y[i + 1]), Math.max(q.y[i + 2], q.y[i + 3]));
        // Auch NaN fällt hier heraus
        if (!(ymax >= y0 && ymin <= y1)) {
            return;
        }
        triangle(q, i, i + 1, i + 2, y0, y1, blend);
        triangle(q, i, i + 2, i + 3, y0, y1, blend);
    }

    private static boolean usable(Quads q, int i) {
        return Math.abs(q.x[i]) < LIMIT && Math.abs(q.y[i]) < LIMIT && Float.isFinite(q.z[i]);
    }

    private void triangle(Quads q, int a, int b, int c, int y0, int y1, boolean blend) {
        if (!usable(q, a) || !usable(q, b) || !usable(q, c)) {
            return;
        }
        long ax = Math.round(q.x[a] * (double) SUB), ay = Math.round(q.y[a] * (double) SUB);
        long bx = Math.round(q.x[b] * (double) SUB), by = Math.round(q.y[b] * (double) SUB);
        long cx = Math.round(q.x[c] * (double) SUB), cy = Math.round(q.y[c] * (double) SUB);
        long area = (bx - ax) * (cy - ay) - (by - ay) * (cx - ax);
        if (area == 0) {
            return;
        }
        if (area < 0) {
            int i = b;
            b = c;
            c = i;
            long l = bx;
            bx = cx;
            cx = l;
            l = by;
            by = cy;
            cy = l;
            area = -area;
        }

        int yStart = (int) Math.max(y0, Math.floorDiv(Math.min(ay, Math.min(by, cy)) - SUB / 2, SUB));
        int yEnd = (int) Math.min(y1 - 1, Math.floorDiv(Math.max(ay, Math.max(by, cy)) - SUB / 2, SUB) + 1);
        if (yStart > yEnd) {
            return;
        }

        // Ebenen für Tiefe und Farbe: f(x, y) = f0 + fx * (x - xa) + fy * (y - ya)
        double s = (double) SUB / area;
        double ux = (cy - ay) * s, vx = (ay - by) * s;
        double uy = (ax - cx) * s, vy = (bx - ax) * s;
        double xa = (double) ax / SUB - 0.5, ya = (double) ay / SUB - 0.5;
        float dzb = q.z[b] - q.z[a], dzc = q.z[c] - q.z[a];
        double zx = dzb * ux + dzc * vx, zy = dzb * uy + dzc * vy;
        // Flächen etwas nach hinten setzen, damit Kanten und Linien auf ihnen sichtbar bleiben
        double range = Math.max(0.0, Math.max(dzb, dzc)) - Math.min(0.0, Math.min(dzb, dzc));
        double z0 = q.z[a] - Math.min(1.5 * (Math.abs(zx) + Math.abs(zy)), range) - 0.05;
        float[] rgb = q.rgb;
        float r0 = rgb[3 * a], g0 = rgb[3 * a + 1], b0 = rgb[3 * a + 2];
        float rb = rgb[3 * b] - r0, gb = rgb[3 * b + 1] - g0, bb = rgb[3 * b + 2] - b0;
        float rc = rgb[3 * c] - r0, gc = rgb[3 * c + 1] - g0, bc = rgb[3 * c + 2] - b0;
        double rx = rb * ux + rc * vx, ry = rb * uy + rc * vy;
        double gx = gb * ux + gc * vx, gy = gb * uy + gc * vy;
        double blx = bb * ux + bc * vx, bly = bb * uy + bc * vy;

        for (int y = yStart; y <= yEnd; y++) {
            long py = (long) y * SUB + SUB / 2;
            long span = clip(ax, ay, bx, by, py, clip(bx, by, cx, cy, py, clip(cx, cy, ax, ay, py, width - 1L)));
            int xs = (int) (span >> 32);
            int xe = (int) span;
            if (xs > xe) {
                continue;
            }
            double dy = y - ya;
            double dx = xs - xa;
            double z = z0 + zx * dx + zy * dy;
            double r = r0 + rx * dx + ry * dy;
            double g = g0 + gx * dx + gy * dy;
            double bl = b0 + blx * dx + bly * dy;
            for (int i = (y - origin) * width + xs, end = i + xe - xs; i <= end; i++) {
                if (z >= depth[i]) {
                    int p = pack((float) r, (float) g, (float) bl);
                    if (blend) {
                        color[i] = mix(color[i], p, q.alpha);
                    } else {
                        color[i] = p;
                        depth[i] = (float) z;
                    }
                }
                z += zx;
                r += rx;
                g += gx;
                bl += blx;
            }
        }
    }

    /**
     * Schränkt den Bereich einer Bildzeile auf die Innenseite einer Kante ein.
     * Ganzzahlig gerechnet: Ein Bildpunkt auf einer gemeinsamen Kante gehört zu
     * genau einem der beiden Dreiecke, sonst gäbe es dort Lücken oder doppelte
     * Überlagerung.
     *
     * @param span erster (obere 32 Bit) und letzter Bildpunkt (untere 32 Bit)
     */
    private static long clip(long ax, long ay, long bx, long by, long py, long span) {
        long dx = bx - ax;
        long dy = by - ay;
        boolean inclusive = dy < 0 || (dy == 0 && dx > 0);
        long c = dx * (py - ay) - dy * (SUB / 2 - ax) - (inclusive ? 0 : 1);
        long first = span >> 32;
        long last = (int) span;
        if (dy > 0) {
            last = Math.min(last, Math.floorDiv(c, dy * SUB));
        } else if (dy < 0) {
            first = Math.max(first, -Math.floorDiv(c, -dy * SUB));
        } else if (c < 0) {
            last = -1;
        }
        if (first > last) {
            return 1L << 32;
        }
        return first << 32 | last;
    }

    private void line(double ax, double ay, double az, double bx, double by, double bz, int rgb, float alpha, float w, int y0, int y1) {
        double dx = bx - ax, dy = by - ay, dz = bz - az;
        if (!Double.isFinite(dx + dy + dz)) {
            return;
        }
        // Auf den sichtbaren Teil kürzen
        double[] t = {0.0, 1.0};
        if (!shorten(-dx, ax + w, t) || !shorten(dx, width + w - ax, t)
                || !shorten(-dy, ay - y0 + w, t) || !shorten(dy, y1 + w - ay, t)) {
            return;
        }
        int brush = Math.max(1, Math.round(w));
        boolean steep = Math.abs(dy) > Math.abs(dx);
        double major = steep ? dy : dx;
        double a = steep ? ay : ax;
        double m0 = a + t[0] * major, m1 = a + t[1] * major;
        int from = (int) Math.floor(Math.min(m0, m1));
        int to = (int) Math.floor(Math.max(m0, m1));
        for (int i = from; i <= to; i++) {
            double f = major == 0.0 ? 0.0 : Math.max(0.0, Math.min(1.0, (i + 0.5 - a) / major));
            float z = (float) (az + f * dz);
            int start = (int) Math.floor((steep ? ax + f * dx : ay + f * dy) - 0.5 * brush + 0.5);
            for (int j = start; j < start + brush; j++) {
                plot(steep ? j : i, steep ? i : j, z, rgb, alpha, y0, y1);
            }
        }
    }

    /** Liang-Barsky: Bereich t auf p * t kleiner gleich q einschränken. */
    private static boolean shorten(double p, double q, double[] t) {
        if (p == 0.0) {
            return q >= 0.0;
        }
        double r = q / p;
        if (p < 0.0) {
            t[0] = Math.max(t[0], r);
        } else {
            t[1] = Math.min(t[1], r);
        }
        return t[0] <= t[1];
    }

    private void dot(Dot d, int y0, int y1) {
        double px = d.p.x(), py = d.p.y();
        if (!(Math.abs(px) < LIMIT && Math.abs(py) < LIMIT)) {
            return;
        }
        double r = Math.max(0.5, d.radius);
        for (int y = Math.max(y0, (int) Math.floor(py - r)); y <= Math.min(y1 - 1, (int) Math.ceil(py + r)); y++) {
            for (int x = (int) Math.floor(px - r); x <= (int) Math.ceil(px + r); x++) {
                double ex = x + 0.5 - px, ey = y + 0.5 - py;
                if (ex * ex + ey * ey <= r * r) {
                    plot(x, y, (float) d.p.z(), d.rgb, d.alpha, y0, y1);
                }
            }
        }
    }

    private void plot(int x, int y, float z, int rgb, float alpha, int y0, int y1) {
        if (x < 0 || x >= width || y < y0 || y >= y1) {
            return;
        }
        int i = (y - origin) * width + x;
        if (z >= depth[i]) {
            color[i] = alpha >= 0.999f ? rgb : mix(color[i], rgb, alpha);
            depth[i] = z;
        }
    }

    private static int mix(int below, int above, float alpha) {
        int f = (int) (alpha * 256.0f + 0.5f);
        int g = 256 - f;
        int rb = ((above & 0xFF00FF) * f + (below & 0xFF00FF) * g) >>> 8 & 0xFF00FF;
        int gr = ((above & 0x00FF00) * f + (below & 0x00FF00) * g) >>> 8 & 0x00FF00;
        return rb | gr;
    }

    // ---- Ausgabe ----------------------------------------------------------

    /** Überträgt den aktuellen Abschnitt mit h Bildzeilen in das Ergebnis. */
    private void resolve(int[] target, int w, int h, int samples) {
        int offset = origin / samples * w;
        if (samples == 1) {
            System.arraycopy(color, 0, target, offset, w * h);
            return;
        }
        int n = samples * samples;
        parallel(h, y -> {
            for (int x = 0; x < w; x++) {
                int r = n / 2, g = n / 2, b = n / 2;
                for (int j = 0; j < samples; j++) {
                    for (int i = 0; i < samples; i++) {
                        int c = color[(y * samples + j) * width + x * samples + i];
                        r += c >> 16 & 255;
                        g += c >> 8 & 255;
                        b += c & 255;
                    }
                }
                target[offset + y * w + x] = r / n << 16 | g / n << 8 | b / n;
            }
        });
    }

    private void drawTexts(BufferedImage image, int samples, double pixelScale) {
        if (texts.isEmpty()) {
            return;
        }
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.scale(pixelScale, pixelScale);
        for (Text t : texts) {
            TextLayout layout = new TextLayout(t.label.text().getIterator(), g.getFontRenderContext());
            g.setColor(t.label.color());
            layout.draw(g, (float) (t.p.x() / samples / pixelScale), (float) (t.p.y() / samples / pixelScale) + layout.getAscent());
        }
        g.dispose();
    }
}
