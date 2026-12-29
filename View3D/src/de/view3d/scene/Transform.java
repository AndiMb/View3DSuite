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

/**
 * Unveränderliche affine Abbildung: p' = M p + t.
 */
public final class Transform {

    public static final Transform IDENTITY = scale(1.0, 1.0, 1.0);

    private final double[] m;
    private final Vector3 t;

    private Transform(double[] m, Vector3 t) {
        this.m = m;
        this.t = t;
    }

    public static Transform scale(double sx, double sy, double sz) {
        return new Transform(new double[]{sx, 0, 0, 0, sy, 0, 0, 0, sz}, Vector3.ZERO);
    }

    public static Transform scale(double s) {
        return scale(s, s, s);
    }

    public static Transform translation(double x, double y, double z) {
        return new Transform(IDENTITY.m, new Vector3(x, y, z));
    }

    public static Transform rotationX(double angle) {
        double c = Math.cos(angle), s = Math.sin(angle);
        return new Transform(new double[]{1, 0, 0, 0, c, -s, 0, s, c}, Vector3.ZERO);
    }

    public static Transform rotationY(double angle) {
        double c = Math.cos(angle), s = Math.sin(angle);
        return new Transform(new double[]{c, 0, s, 0, 1, 0, -s, 0, c}, Vector3.ZERO);
    }

    public static Transform rotationZ(double angle) {
        double c = Math.cos(angle), s = Math.sin(angle);
        return new Transform(new double[]{c, -s, 0, s, c, 0, 0, 0, 1}, Vector3.ZERO);
    }

    /**
     * Abbildung der Einheitsvektoren auf die drei Achsen, danach Verschiebung.
     */
    public static Transform axes(Vector3 x, Vector3 y, Vector3 z, Vector3 origin) {
        return new Transform(new double[]{x.x(), y.x(), z.x(), x.y(), y.y(), z.y(), x.z(), y.z(), z.z()}, origin);
    }

    /**
     * @param first zuerst angewendete Abbildung
     * @return Verkettung p' = this(first(p))
     */
    public Transform multiply(Transform first) {
        double[] r = new double[9];
        for (int i = 0; i < 3; i++) {
            for (int j = 0; j < 3; j++) {
                r[3 * i + j] = m[3 * i] * first.m[j] + m[3 * i + 1] * first.m[3 + j] + m[3 * i + 2] * first.m[6 + j];
            }
        }
        return new Transform(r, apply(first.t));
    }

    public Vector3 apply(Vector3 p) {
        return apply(p.x(), p.y(), p.z());
    }

    public Vector3 apply(double x, double y, double z) {
        return new Vector3(
                m[0] * x + m[1] * y + m[2] * z + t.x(),
                m[3] * x + m[4] * y + m[5] * z + t.y(),
                m[6] * x + m[7] * y + m[8] * z + t.z());
    }

    /**
     * Abbildung für Normalen (Kofaktormatrix, also bis auf die Länge die
     * transponierte Inverse). Bleibt auch bei ungleicher Skalierung senkrecht.
     */
    public Transform forNormals() {
        return new Transform(new double[]{
            m[4] * m[8] - m[5] * m[7], m[5] * m[6] - m[3] * m[8], m[3] * m[7] - m[4] * m[6],
            m[2] * m[7] - m[1] * m[8], m[0] * m[8] - m[2] * m[6], m[1] * m[6] - m[0] * m[7],
            m[1] * m[5] - m[2] * m[4], m[2] * m[3] - m[0] * m[5], m[0] * m[4] - m[1] * m[3]}, Vector3.ZERO);
    }
}
