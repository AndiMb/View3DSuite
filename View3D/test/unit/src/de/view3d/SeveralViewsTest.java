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
package de.view3d;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import de.view3d.scene.ColorRGBA;
import de.view3d.scene.Mesh;
import de.view3d.scene.Vector3;
import java.awt.Container;
import java.awt.EventQueue;
import java.awt.GraphicsEnvironment;
import java.awt.GridLayout;
import java.awt.Component;
import java.awt.image.BufferedImage;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.JTabbedPane;
import org.junit.Assume;
import org.junit.Test;

/** Mehrere Ansichten nebeneinander, in Tabs und in eigenen Fenstern. */
public class SeveralViewsTest {

    private static View3D view(ColorRGBA color, double size) {
        View3D view = new View3D();
        Mesh mesh = new Mesh(new Vector3[]{new Vector3(0, 0, 0), new Vector3(size, 0, 0), new Vector3(size, size, 0), new Vector3(0, size, 0)});
        mesh.setColor(color);
        view.setShape3D(List.of(mesh), 1.0);
        return view;
    }

    private static void layout(Component c) {
        c.doLayout();
        if (c instanceof Container p) {
            for (Component child : p.getComponents()) {
                layout(child);
            }
        }
    }

    private static int[] paint(Component c) {
        BufferedImage image = new BufferedImage(c.getWidth(), c.getHeight(), BufferedImage.TYPE_INT_RGB);
        c.paint(image.createGraphics());
        return image.getRGB(0, 0, c.getWidth(), c.getHeight(), null, 0, c.getWidth());
    }

    private static int[] paintAlone(ColorRGBA color, double size, int w, int h) {
        View3D view = view(color, size);
        view.setSize(w, h);
        layout(view);
        return paint(view);
    }

    @Test
    public void viewsDoNotInfluenceEachOther() throws Exception {
        EventQueue.invokeAndWait(() -> {
            View3D red = view(ColorRGBA.RED, 1.0);
            View3D blue = view(ColorRGBA.BLUE, 3.0);
            red.setSize(500, 400);
            blue.setSize(300, 700);
            layout(red);
            layout(blue);
            for (int i = 0; i < 3; i++) {
                assertArrayEquals(paintAlone(ColorRGBA.RED, 1.0, 500, 400), paint(red));
                assertArrayEquals(paintAlone(ColorRGBA.BLUE, 3.0, 300, 700), paint(blue));
                red.viewDiagonal();
            }
        });
    }

    @Test
    public void manyLargeViewsNeedLittleMemory() throws Exception {
        List<View3D> views = new ArrayList<>();
        long before = usedMemory();
        EventQueue.invokeAndWait(() -> {
            for (int i = 0; i < 5; i++) {
                View3D view = view(ColorRGBA.RED, 1.0);
                view.setSize(1920, 1080);
                layout(view);
                paint(view);
                views.add(view);
            }
        });
        long megabytes = usedMemory() - before >> 20;
        assertTrue(views.size() + " Ansichten: " + megabytes + " MB", megabytes < 100);
    }

    private static long usedMemory() {
        System.gc();
        return ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed();
    }

    @Test
    public void tabsWindowsAndSettings() throws Exception {
        Assume.assumeFalse(GraphicsEnvironment.isHeadless());
        View3D[] v = new View3D[4];
        JFrame[] frames = new JFrame[2];
        JTabbedPane tabs = new JTabbedPane();
        java.awt.Color background = View3DProperties.getDefault().getColor1();
        try {
            EventQueue.invokeAndWait(() -> {
                for (int i = 0; i < v.length; i++) {
                    v[i] = view(i % 2 == 0 ? ColorRGBA.RED : ColorRGBA.BLUE, 1.0 + i);
                }
                // Zwei Tabs, daneben eine dritte Ansicht, die vierte in einem eigenen Fenster
                tabs.add("A", v[0]);
                tabs.add("B", v[1]);
                JPanel both = new JPanel(new GridLayout(1, 2));
                both.add(tabs);
                both.add(v[2]);
                for (int i = 0; i < 2; i++) {
                    frames[i] = new JFrame();
                    frames[i].setFocusableWindowState(false);
                    frames[i].add(i == 0 ? both : v[3]);
                    frames[i].setSize(900, 500);
                    frames[i].setVisible(true);
                }
            });
            check(v, true, false, true, true);
            EventQueue.invokeAndWait(() -> tabs.setSelectedIndex(1));
            check(v, false, true, true, true);
            // Hintergrundfarbe gilt sofort für alle sichtbaren, für verborgene beim Zeigen
            EventQueue.invokeAndWait(() -> View3DProperties.getDefault().setColor1(java.awt.Color.YELLOW));
            check(v, false, true, true, true);
            // Tab B abdocken: Bauteil wechselt das Fenster, A wird sichtbar
            EventQueue.invokeAndWait(() -> {
                tabs.remove(v[1]);
                frames[1].getContentPane().removeAll();
                frames[1].add(v[1]);
                frames[1].revalidate();
            });
            check(v, true, true, true, false);
            // Fenster schließen, die anderen Ansichten bleiben heil
            EventQueue.invokeAndWait(frames[1]::dispose);
            check(v, true, false, true, false);
        } finally {
            EventQueue.invokeAndWait(() -> {
                View3DProperties.getDefault().setColor1(background);
                for (JFrame f : frames) {
                    if (f != null) {
                        f.dispose();
                    }
                }
            });
        }
    }

    /** Sichtbare Ansichten zeigen dasselbe wie eine neue Ansicht gleicher Größe. */
    private static void check(View3D[] views, boolean... showing) throws Exception {
        Thread.sleep(300);
        EventQueue.invokeAndWait(() -> {
            for (int i = 0; i < views.length; i++) {
                if (!showing[i]) {
                    assertFalse("Ansicht " + i, views[i].isShowing());
                    continue;
                }
                assertTrue("Ansicht " + i, views[i].isShowing());
                Component canvas = views[i].getComponent(1);
                View3D fresh = view(i % 2 == 0 ? ColorRGBA.RED : ColorRGBA.BLUE, 1.0 + i);
                fresh.setSize(views[i].getSize());
                layout(fresh);
                assertTrue("Ansicht " + i, Arrays.equals(paint(fresh.getComponent(1)), paint(canvas)));
            }
        });
    }
}
