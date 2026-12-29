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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import de.view3d.scene.ColorRGBA;
import de.view3d.scene.Line;
import de.view3d.scene.Mesh;
import de.view3d.scene.Node;
import de.view3d.scene.Spatial;
import de.view3d.scene.Transform;
import de.view3d.scene.Vector3;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.Random;
import org.junit.Test;

public class SceneRendererTest {

    private static final int SIZE = 64;
    private static final int WHITE = 0xFFFFFF;

    private static BufferedImage render(Spatial... parts) {
        Node scene = new Node();
        for (Spatial s : parts) {
            scene.attachChild(s);
        }
        return new SceneRenderer().render(scene, Transform.IDENTITY, SIZE, SIZE, 1, 1.0, Color.WHITE, Color.WHITE);
    }

    private static int pixel(BufferedImage image, int x, int y) {
        return image.getRGB(x, y) & 0xFFFFFF;
    }

    private static Mesh square(double from, double to, double z, ColorRGBA color) {
        Mesh mesh = new Mesh(new Vector3[]{new Vector3(from, from, z), new Vector3(to, from, z), new Vector3(to, to, z), new Vector3(from, to, z)});
        mesh.setColor(color);
        return mesh;
    }

    @Test
    public void fillsExactlyTheCoveredPixels() {
        BufferedImage image = render(square(10, 20, 0, ColorRGBA.RED));
        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                boolean inside = x >= 10 && x < 20 && y >= 10 && y < 20;
                assertEquals(x + "," + y, inside ? 0xFF0000 : WHITE, pixel(image, x, y));
            }
        }
    }

    @Test
    public void nearerSurfaceHidesFartherOneInAnyOrder() {
        Mesh near = square(10, 30, 5, ColorRGBA.RED);
        Mesh far = square(20, 40, -5, ColorRGBA.BLUE);
        for (BufferedImage image : List.of(render(near, far), render(far, near))) {
            assertEquals(0xFF0000, pixel(image, 25, 25));
            assertEquals(0x0000FF, pixel(image, 35, 35));
        }
    }

    /** Benachbarte Vierecke mit unrunden Koordinaten: keine Lücke, keine doppelte Überlagerung. */
    @Test
    public void sharedEdgesOfTransparentQuadsAreDrawnOnce() {
        Random random = new Random(1);
        int n = 8;
        Vector3[][] grid = new Vector3[n + 1][n + 1];
        for (int i = 0; i <= n; i++) {
            for (int j = 0; j <= n; j++) {
                double jitter = i == 0 || j == 0 || i == n || j == n ? 0.0 : 2.0;
                grid[i][j] = new Vector3(2 + i * 7.5 + jitter * random.nextDouble(), 2 + j * 7.5 + jitter * random.nextDouble(), 0);
            }
        }
        Vector3[] v = new Vector3[4 * n * n];
        int k = 0;
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) {
                v[k++] = grid[i][j];
                v[k++] = grid[i + 1][j];
                v[k++] = grid[i + 1][j + 1];
                v[k++] = grid[i][j + 1];
            }
        }
        Mesh mesh = new Mesh(v);
        mesh.setColor(ColorRGBA.BLACK.withAlpha(0.5f));
        BufferedImage image = render(mesh);
        int expected = pixel(image, 30, 30);
        assertTrue(expected != WHITE);
        for (int y = 2; y < 62; y++) {
            for (int x = 2; x < 62; x++) {
                assertEquals(x + "," + y, expected, pixel(image, x, y));
            }
        }
    }

    @Test
    public void transparentSurfacesAreBlendedBackToFront() {
        Mesh near = square(10, 30, 5, ColorRGBA.RED.withAlpha(0.5f));
        Mesh far = square(10, 30, -5, ColorRGBA.BLUE.withAlpha(0.5f));
        int expected = pixel(render(far, near), 20, 20);
        assertEquals(expected, pixel(render(near, far), 20, 20));
        assertTrue("Rot liegt vorn", (expected >> 16 & 255) > (expected & 255));
    }

    @Test
    public void lineOnATiltedSurfaceStaysVisible() {
        Mesh tilted = new Mesh(new Vector3[]{new Vector3(0, 0, 0), new Vector3(SIZE, 0, 100), new Vector3(SIZE, SIZE, 100), new Vector3(0, SIZE, 0)});
        BufferedImage image = render(tilted, new Line(List.of(new Vector3(0, 32.5, 0), new Vector3(SIZE, 32.5, 100)), ColorRGBA.RED, 1.0f));
        for (int x = 0; x < SIZE; x++) {
            assertEquals("x=" + x, 0xFF0000, pixel(image, x, 32));
        }
    }

    @Test
    public void invalidAndHugeCoordinatesAreSkipped() {
        double nan = Double.NaN;
        Mesh broken = new Mesh(new Vector3[]{new Vector3(nan, 0, 0), new Vector3(10, 0, nan), new Vector3(10, 10, 0), new Vector3(0, 10, 0)});
        Line endless = new Line(List.of(new Vector3(-1e12, 5.5, 0), new Vector3(1e12, 5.5, 0), new Vector3(nan, 0, 0)), ColorRGBA.RED, 1.0f);
        BufferedImage image = render(broken, square(-1e9, 1e9, -1, ColorRGBA.BLUE), endless);
        assertEquals(0xFF0000, pixel(image, 40, 5));
        assertEquals(WHITE, pixel(image, 40, 40));
    }

    @Test
    public void incompleteQuadsAreLeftOutTogetherWithTheirNormalsAndColors() {
        Vector3[] v = new Vector3[12];
        Vector3[] normals = new Vector3[12];
        ColorRGBA[] colors = new ColorRGBA[12];
        for (int i = 0; i < 4; i++) {
            v[4 + i] = new Vector3(i, 1, 2);
            normals[4 + i] = new Vector3(0, 0, 1);
            colors[4 + i] = ColorRGBA.RED;
        }
        v[8] = Vector3.ZERO;
        Mesh mesh = new Mesh(v);
        mesh.setNormals(normals);
        mesh.setColors(colors);
        assertEquals(4, mesh.getVertexCount());
        assertEquals(3.0f, mesh.getVertices()[9], 0.0f);
        assertEquals(1.0f, mesh.getNormals()[2], 0.0f);
        assertEquals(1.0f, mesh.getColors()[0], 0.0f);
    }

    @Test
    public void normalsStayPerpendicularUnderUnevenScaling() {
        Transform t = Transform.scale(1, 1, 10).multiply(Transform.rotationX(0.7));
        Vector3 a = new Vector3(1, 2, 0), b = new Vector3(-1, 0.5, 0);
        Vector3 n = t.forNormals().apply(new Vector3(0, 0, 1));
        assertEquals(0.0, n.dot(t.apply(a)), 1e-9);
        assertEquals(0.0, n.dot(t.apply(b)), 1e-9);
    }

    /** Große Bilder entstehen in Abschnitten; an den Übergängen darf nichts zu sehen sein. */
    @Test
    public void largeImagesHaveNoSeams() {
        int w = 1500, h = 3000, part = 100;
        Mesh a = new Mesh(new Vector3[]{new Vector3(13.3, 7.1, 0), new Vector3(1480.2, 90.7, 300), new Vector3(1400.9, 2950.4, -200), new Vector3(70.6, 2801.8, 50)});
        a.setColor(ColorRGBA.RED.withAlpha(0.6f));
        Node scene = new Node();
        scene.attachChild(a);
        scene.attachChild(a.asWireframe());
        scene.attachChild(new Line(List.of(new Vector3(0, 0, 0), new Vector3(w, h, 10)), ColorRGBA.BLUE, 3.0f));
        SceneRenderer renderer = new SceneRenderer();
        BufferedImage whole = renderer.render(scene, Transform.IDENTITY, w, h, 2, 1.0, Color.WHITE, Color.WHITE);
        for (int y = 0; y < h; y += part) {
            BufferedImage piece = renderer.render(scene, Transform.translation(0, -y, 0), w, part, 2, 1.0, Color.WHITE, Color.WHITE);
            org.junit.Assert.assertArrayEquals("ab Zeile " + y, piece.getRGB(0, 0, w, part, null, 0, w), whole.getRGB(0, y, w, part, null, 0, w));
        }
    }
}
