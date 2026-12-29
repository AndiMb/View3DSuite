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

import java.util.ArrayList;
import java.util.List;

/**
 * Baut Rotationskörper um die y-Achse aus Kegelstümpfen zusammen.
 */
public final class Solid {

    private final int segments;
    private final List<Vector3> vertices = new ArrayList<>();
    private final List<Vector3> normals = new ArrayList<>();

    /**
     * @param segments Anzahl der Unterteilungen am Umfang
     */
    public Solid(int segments) {
        this.segments = segments;
    }

    /**
     * Mantel zwischen zwei Kreisen. Gleiche Höhen ergeben eine Kreisfläche,
     * Radius 0 eine Spitze.
     */
    public Solid frustum(double y0, double r0, double y1, double r1) {
        double dy = y1 - y0;
        double dr = r0 - r1;
        for (int i = 0; i < segments; i++) {
            double a = 2.0 * Math.PI * i / segments;
            double b = 2.0 * Math.PI * (i + 1) / segments;
            vertices.add(ring(a, r0, y0));
            vertices.add(ring(b, r0, y0));
            vertices.add(ring(b, r1, y1));
            vertices.add(ring(a, r1, y1));
            Vector3 na = ring(a, dy, dr).normalize();
            Vector3 nb = ring(b, dy, dr).normalize();
            normals.add(na);
            normals.add(nb);
            normals.add(nb);
            normals.add(na);
        }
        return this;
    }

    private static Vector3 ring(double angle, double r, double y) {
        return new Vector3(r * Math.cos(angle), y, r * Math.sin(angle));
    }

    public Mesh build(ColorRGBA color) {
        Mesh mesh = new Mesh(vertices.toArray(Vector3[]::new));
        mesh.setNormals(normals.toArray(Vector3[]::new));
        mesh.setColor(color);
        return mesh;
    }
}
