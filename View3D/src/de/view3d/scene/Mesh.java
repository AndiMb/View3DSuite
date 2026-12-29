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
package de.view3d.scene;

import java.util.stream.IntStream;

/**
 * Fläche aus Vierecken. Je vier aufeinanderfolgende Punkte bilden ein Viereck.
 * <p>
 * Ein Netz mit Normalen wird beleuchtet, eines ohne Normalen erscheint genau in
 * den angegebenen Farben.
 */
public final class Mesh implements Spatial {

    private final float[] vertices;
    /** Nummern der übernommenen Vierecke oder null, wenn es alle sind. */
    private final int[] used;
    private float[] normals;
    private float[] colors;
    private ColorRGBA color = ColorRGBA.WHITE;
    private boolean wireframe = false;

    /**
     * @param points Punkte; Vierecke mit nicht belegten Einträgen (null) werden
     * weggelassen, auch bei {@link #setNormals} und {@link #setColors}
     */
    public Mesh(Vector3[] points) {
        checkCount(points.length);
        used = IntStream.range(0, points.length / 4)
                .filter(q -> points[4 * q] != null && points[4 * q + 1] != null && points[4 * q + 2] != null && points[4 * q + 3] != null)
                .toArray();
        vertices = toArray(points);
    }

    /**
     * @param vertices x, y, z je Punkt
     */
    public Mesh(float[] vertices) {
        checkCount(vertices.length / 3.0);
        this.vertices = vertices;
        this.used = null;
    }

    private static void checkCount(double points) {
        if (points % 4 != 0) {
            throw new IllegalArgumentException("Anzahl der Punkte ist kein Vielfaches von 4: " + points);
        }
    }

    public int getVertexCount() {
        return vertices.length / 3;
    }

    /**
     * @return x, y, z je Punkt (keine Kopie)
     */
    public float[] getVertices() {
        return vertices;
    }

    /**
     * @return x, y, z je Punkt oder null (keine Kopie)
     */
    public float[] getNormals() {
        return normals;
    }

    /**
     * @param normals je Punkt, wie im Konstruktor übergeben; für fehlende
     * Einträge (null) wird die Normale des Vierecks verwendet
     */
    public void setNormals(Vector3[] normals) {
        Vector3[] complete = normals.clone();
        for (int i = 0; i < getVertexCount(); i++) {
            if (complete[source(i)] == null) {
                int q = i - i % 4;
                complete[source(i)] = vertex(q + 2).add(vertex(q).multiply(-1.0))
                        .cross(vertex(q + 3).add(vertex(q + 1).multiply(-1.0))).normalize();
            }
        }
        setNormals(toArray(complete));
    }

    public void setNormals(float[] normals) {
        if (normals.length != vertices.length) {
            throw new IllegalArgumentException("Anzahl der Normalen passt nicht zu den Punkten");
        }
        this.normals = normals;
    }

    /**
     * @return Rot, Grün, Blau je Punkt oder null (keine Kopie)
     */
    public float[] getColors() {
        return colors;
    }

    /**
     * Farben je Punkt. Die Deckkraft gilt für das ganze Netz, siehe {@link #setColor}.
     */
    public void setColors(ColorRGBA[] c) {
        float[] a = new float[vertices.length];
        for (int i = 0; i < getVertexCount(); i++) {
            ColorRGBA p = c[source(i)];
            a[3 * i] = p.red();
            a[3 * i + 1] = p.green();
            a[3 * i + 2] = p.blue();
        }
        colors = a;
    }

    public ColorRGBA getColor() {
        return color;
    }

    /**
     * Farbe und Deckkraft des ganzen Netzes.
     */
    public void setColor(ColorRGBA color) {
        this.color = color;
    }

    public boolean isWireframe() {
        return wireframe;
    }

    /**
     * Nur die Kanten statt der Fläche zeichnen.
     */
    public void setWireframe(boolean wireframe) {
        this.wireframe = wireframe;
    }

    /**
     * @return Kanten dieses Netzes, deckend; Punkte und Farben werden gemeinsam genutzt
     */
    public Mesh asWireframe() {
        Mesh mesh = new Mesh(vertices);
        mesh.colors = colors;
        mesh.color = color.withAlpha(1.0f);
        mesh.wireframe = true;
        return mesh;
    }

    private Vector3 vertex(int i) {
        return new Vector3(vertices[3 * i], vertices[3 * i + 1], vertices[3 * i + 2]);
    }

    /** @return Stelle des Punktes i in den übergebenen Feldern */
    private int source(int i) {
        return used == null ? i : 4 * used[i / 4] + i % 4;
    }

    private float[] toArray(Vector3[] v) {
        int count = used == null ? v.length : 4 * used.length;
        float[] a = new float[count * 3];
        for (int i = 0; i < count; i++) {
            Vector3 p = v[source(i)];
            a[3 * i] = (float) p.x();
            a[3 * i + 1] = (float) p.y();
            a[3 * i + 2] = (float) p.z();
        }
        return a;
    }
}
