package com.radiomod.server;

import java.awt.geom.Area;
import java.awt.geom.Path2D;
import java.awt.geom.PathIterator;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import xyz.jpenilla.squaremap.api.Point;
import xyz.jpenilla.squaremap.api.marker.MultiPolygon;

/** Unions sampled cells and bevels staircase corners without adding RF samples. */
final class CoverageOutline {
    private CoverageOutline() { }

    record Rectangle(int x1, int z1, int x2, int z2) { }

    static List<List<MultiPolygon.MultiPolygonPart>> mergeBands(List<List<Rectangle>> bands) {
        List<List<MultiPolygon.MultiPolygonPart>> outlines = new ArrayList<>(bands.size());
        List<Rectangle> cumulative = new ArrayList<>();
        Area stronger = new Area();
        // Build nested contours, then cut each stronger contour out of the one underneath.
        // This gives both colors the same boundary without stacking translucent fills.
        for (int i = bands.size() - 1; i >= 0; i--) {
            cumulative.addAll(bands.get(i));
            Area contour = smooth(sampledArea(cumulative));
            contour.add(stronger);
            Area visible = new Area(contour);
            visible.subtract(stronger);
            outlines.addFirst(parts(visible));
            stronger = contour;
        }
        return outlines;
    }

    private static Area sampledArea(List<Rectangle> rectangles) {
        Path2D.Double cells = new Path2D.Double();
        for (Rectangle cell : rectangles) {
            cells.moveTo(cell.x1, cell.z1);
            cells.lineTo(cell.x2, cell.z1);
            cells.lineTo(cell.x2, cell.z2);
            cells.lineTo(cell.x1, cell.z2);
            cells.closePath();
        }

        return new Area(cells);
    }

    private static Area smooth(Area area) {
        Path2D.Double path = new Path2D.Double(Path2D.WIND_EVEN_ODD);
        for (List<Vertex> ring : vertices(area)) {
            List<Vertex> beveled = bevel(ring);
            Vertex first = beveled.getFirst();
            path.moveTo(first.x, first.z);
            for (int i = 1; i < beveled.size(); i++) {
                Vertex point = beveled.get(i);
                path.lineTo(point.x, point.z);
            }
            path.closePath();
        }
        return new Area(path);
    }

    private static List<List<Vertex>> vertices(Area area) {
        List<List<Vertex>> rings = new ArrayList<>();
        var iterator = area.getPathIterator(null);
        double[] xy = new double[6];
        List<Vertex> vertices = new ArrayList<>();
        while (!iterator.isDone()) {
            switch (iterator.currentSegment(xy)) {
                case PathIterator.SEG_MOVETO -> {
                    vertices.clear();
                    vertices.add(new Vertex(xy[0], xy[1]));
                }
                case PathIterator.SEG_LINETO -> vertices.add(new Vertex(xy[0], xy[1]));
                case PathIterator.SEG_CLOSE -> {
                    if (vertices.getFirst().equals(vertices.getLast())) vertices.removeLast();
                    if (vertices.size() >= 3) rings.add(List.copyOf(vertices));
                }
                default -> throw new IllegalStateException("Expected a linear coverage outline");
            }
            iterator.next();
        }

        return rings;
    }

    private static List<MultiPolygon.MultiPolygonPart> parts(Area area) {
        List<Ring> shells = new ArrayList<>();
        List<Ring> holes = new ArrayList<>();
        for (List<Vertex> vertices : vertices(area)) {
            Ring ring = ring(vertices);
            (ring.area < 0 ? shells : holes).add(ring);
        }
        // The smallest containing shell owns the hole, including when there are islands inside holes.
        shells.sort(Comparator.comparingDouble(shell -> Math.abs(shell.area)));
        Map<Ring, List<List<Point>>> holesByShell = new HashMap<>();
        for (Ring hole : holes) {
            for (Ring shell : shells) {
                if (!shell.path.contains(hole.first.x, hole.first.z)) continue;
                holesByShell.computeIfAbsent(shell, ignored -> new ArrayList<>()).add(hole.outline);
                break;
            }
        }
        return shells.stream().map(shell -> MultiPolygon.part(
                shell.outline, holesByShell.getOrDefault(shell, List.of()))).toList();
    }

    private static Ring ring(List<Vertex> vertices) {
        Path2D.Double path = new Path2D.Double();
        Vertex first = vertices.getFirst();
        path.moveTo(first.x, first.z);
        double area = 0;
        List<Point> outline = new ArrayList<>();
        int count = vertices.size();
        for (int i = 0; i < count; i++) {
            Vertex point = vertices.get(i);
            Vertex after = vertices.get((i + 1) % count);
            area += point.x * after.z - after.x * point.z;
            path.lineTo(after.x, after.z);
            outline.add(Point.of(point.x, point.z));
        }
        path.closePath();
        return new Ring(first, path, area, List.copyOf(outline));
    }

    private static List<Vertex> bevel(List<Vertex> vertices) {
        List<Vertex> outline = new ArrayList<>();
        int count = vertices.size();
        for (int i = 0; i < count; i++) {
            Vertex before = vertices.get((i + count - 1) % count);
            Vertex point = vertices.get(i);
            Vertex after = vertices.get((i + 1) % count);
            double inX = point.x - before.x, inZ = point.z - before.z;
            double outX = after.x - point.x, outZ = after.z - point.z;
            if (inX * outZ == inZ * outX) continue;
            // Keep the bevel local so narrow islands and holes stay visible.
            double trim = Math.min(42, Math.min(Math.hypot(inX, inZ), Math.hypot(outX, outZ)) / 3);
            outline.add(new Vertex(point.x - Math.signum(inX) * trim, point.z - Math.signum(inZ) * trim));
            outline.add(new Vertex(point.x + Math.signum(outX) * trim, point.z + Math.signum(outZ) * trim));
        }
        return outline;
    }

    private record Vertex(double x, double z) { }
    private record Ring(Vertex first, Path2D path, double area, List<Point> outline) { }
}
