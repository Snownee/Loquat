package snownee.loquat.client;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Exposed surface of a union of axis-aligned boxes, computed by coordinate compression. Coplanar faces are merged
 * into maximal rectangles, and only the true outer boundary edges of the surface are emitted.
 */
public final class UnionShell {

	public record Face(int axis, double coord, double u1, double v1, double u2, double v2) {
	}

	public record Edge(Vec3 from, Vec3 to) {
	}

	private record GridEdge(int axis, int x, int y, int z) {
	}

	private record LineKey(int axis, int f1, int f2) {
	}

	private final List<Face> faces;
	private final List<Edge> edges;

	private UnionShell(List<Face> faces, List<Edge> edges) {
		this.faces = List.copyOf(faces);
		this.edges = List.copyOf(edges);
	}

	public List<Face> faces() {
		return faces;
	}

	public List<Edge> edges() {
		return edges;
	}

	public static Vec3 corner(Face face, boolean highU, boolean highV) {
		double u = highU ? face.u2() : face.u1();
		double v = highV ? face.v2() : face.v1();
		return switch (face.axis()) {
			case 0 -> new Vec3(face.coord(), u, v);
			case 1 -> new Vec3(v, face.coord(), u);
			default -> new Vec3(u, v, face.coord());
		};
	}

	public static UnionShell build(List<AABB> boxes) {
		double[][] coords = {coords(boxes, 0), coords(boxes, 1), coords(boxes, 2)};
		int[] sizes = {coords[0].length - 1, coords[1].length - 1, coords[2].length - 1};
		int total = sizes[0] * sizes[1] * sizes[2];
		long[] occupied = new long[(total + 63) >>> 6];
		for (AABB box : boxes) {
			int x0 = Arrays.binarySearch(coords[0], box.minX);
			int y0 = Arrays.binarySearch(coords[1], box.minY);
			int z0 = Arrays.binarySearch(coords[2], box.minZ);
			int x1 = Arrays.binarySearch(coords[0], box.maxX);
			int y1 = Arrays.binarySearch(coords[1], box.maxY);
			int z1 = Arrays.binarySearch(coords[2], box.maxZ);
			for (int z = z0; z < z1; z++) {
				for (int y = y0; y < y1; y++) {
					for (int x = x0; x < x1; x++) {
						int index = x + sizes[0] * (y + sizes[1] * z);
						occupied[index >>> 6] |= 1L << index;
					}
				}
			}
		}

		List<Face> faces = new ArrayList<>();
		Set<GridEdge> gridEdges = new HashSet<>();
		int[] cell = new int[3];
		int[] vertex = new int[3];
		for (int axis = 0; axis < 3; axis++) {
			int ua = (axis + 1) % 3;
			int va = (axis + 2) % 3;
			int nu = sizes[ua];
			int nv = sizes[va];
			boolean[] mask = new boolean[nu * nv];
			boolean[] visited = new boolean[nu * nv];
			double[] uCoords = coords[ua];
			double[] vCoords = coords[va];
			for (int plane = 0; plane <= sizes[axis]; plane++) {
				Arrays.fill(mask, false);
				Arrays.fill(visited, false);
				for (int v = 0; v < nv; v++) {
					for (int u = 0; u < nu; u++) {
						cell[axis] = plane;
						cell[ua] = u;
						cell[va] = v;
						boolean right = plane < sizes[axis] && occupied(occupied, sizes, cell[0], cell[1], cell[2]);
						boolean left;
						if (plane > 0) {
							cell[axis] = plane - 1;
							left = occupied(occupied, sizes, cell[0], cell[1], cell[2]);
						} else {
							left = false;
						}
						mask[u + nu * v] = left != right;
					}
				}

				for (int v = 0; v < nv; v++) {
					for (int u = 0; u < nu; u++) {
						int index = u + nu * v;
						if (!mask[index] || visited[index]) {
							continue;
						}
						int u2 = u + 1;
						while (u2 < nu && mask[u2 + nu * v] && !visited[u2 + nu * v]) {
							u2++;
						}
						int v2 = v + 1;
						heightLoop:
						while (v2 < nv) {
							for (int uu = u; uu < u2; uu++) {
								int index2 = uu + nu * v2;
								if (!mask[index2] || visited[index2]) {
									break heightLoop;
								}
							}
							v2++;
						}
						for (int vv = v; vv < v2; vv++) {
							for (int uu = u; uu < u2; uu++) {
								visited[uu + nu * vv] = true;
							}
						}
						faces.add(new Face(axis, coords[axis][plane], uCoords[u], vCoords[v], uCoords[u2], vCoords[v2]));
					}
				}

				for (int v = 0; v < nv; v++) {
					for (int u = 0; u < nu; u++) {
						if (!mask[u + nu * v]) {
							continue;
						}
						vertex[axis] = plane;
						if (u == 0 || !mask[(u - 1) + nu * v]) {
							vertex[ua] = u;
							vertex[va] = v;
							addEdge(gridEdges, vertex, va);
						}
						if (u == nu - 1 || !mask[(u + 1) + nu * v]) {
							vertex[ua] = u + 1;
							vertex[va] = v;
							addEdge(gridEdges, vertex, va);
						}
						if (v == 0 || !mask[u + nu * (v - 1)]) {
							vertex[ua] = u;
							vertex[va] = v;
							addEdge(gridEdges, vertex, ua);
						}
						if (v == nv - 1 || !mask[u + nu * (v + 1)]) {
							vertex[ua] = u;
							vertex[va] = v + 1;
							addEdge(gridEdges, vertex, ua);
						}
					}
				}
			}
		}

		Map<LineKey, TreeSet<Integer>> lineSets = new HashMap<>();
		for (GridEdge edge : gridEdges) {
			int[] v = {edge.x(), edge.y(), edge.z()};
			int axis = edge.axis();
			LineKey key = new LineKey(axis, v[(axis + 1) % 3], v[(axis + 2) % 3]);
			lineSets.computeIfAbsent(key, $ -> new TreeSet<>()).add(v[axis]);
		}
		List<Edge> edges = new ArrayList<>();
		for (Map.Entry<LineKey, TreeSet<Integer>> entry : lineSets.entrySet()) {
			LineKey key = entry.getKey();
			int axis = key.axis();
			int a1 = (axis + 1) % 3;
			int a2 = (axis + 2) % 3;
			int segmentStart = -1;
			int previous = -1;
			for (int start : entry.getValue()) {
				if (segmentStart < 0) {
					segmentStart = start;
					previous = start;
				} else if (start == previous + 1) {
					previous = start;
				} else {
					edges.add(edge(coords, axis, a1, a2, key, segmentStart, previous + 1));
					segmentStart = start;
					previous = start;
				}
			}
			edges.add(edge(coords, axis, a1, a2, key, segmentStart, previous + 1));
		}
		return new UnionShell(faces, edges);
	}

	private static Edge edge(double[][] coords, int axis, int a1, int a2, LineKey key, int start, int end) {
		int[] from = new int[3];
		int[] to = new int[3];
		from[axis] = start;
		to[axis] = end;
		from[a1] = to[a1] = key.f1();
		from[a2] = to[a2] = key.f2();
		return new Edge(vertex(coords, from), vertex(coords, to));
	}

	private static Vec3 vertex(double[][] coords, int[] index) {
		return new Vec3(coords[0][index[0]], coords[1][index[1]], coords[2][index[2]]);
	}

	private static boolean occupied(long[] bits, int[] sizes, int x, int y, int z) {
		int index = x + sizes[0] * (y + sizes[1] * z);
		return (bits[index >>> 6] & (1L << index)) != 0;
	}

	private static void addEdge(Set<GridEdge> edges, int[] vertex, int axis) {
		edges.add(new GridEdge(axis, vertex[0], vertex[1], vertex[2]));
	}

	private static double[] coords(List<AABB> boxes, int axis) {
		double[] values = new double[boxes.size() * 2];
		int i = 0;
		for (AABB box : boxes) {
			values[i++] = min(box, axis);
			values[i++] = max(box, axis);
		}
		Arrays.sort(values);
		int size = 1;
		for (int j = 1; j < values.length; j++) {
			if (values[j] != values[size - 1]) {
				values[size++] = values[j];
			}
		}
		return Arrays.copyOf(values, size);
	}

	private static double min(AABB box, int axis) {
		return switch (axis) {
			case 0 -> box.minX;
			case 1 -> box.minY;
			default -> box.minZ;
		};
	}

	private static double max(AABB box, int axis) {
		return switch (axis) {
			case 0 -> box.maxX;
			case 1 -> box.maxY;
			default -> box.maxZ;
		};
	}

}
