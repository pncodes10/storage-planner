package com.storageplanner.core;

import java.io.File;

/**
 * The test folder of the debug build's test mode: a folder at the top of the phone's storage that works like a small
 * phone of its own (DCIM, Download, WhatsApp... inside it). In test mode only what is inside it is analysed and only
 * that may be moved to the bin; outside test mode the analysis skips it, so test files never get into the real plan.
 */
public final class TestFolder {
    private TestFolder() {}

    /** Its name, directly under the storage root. */
    public static final String NAME = "StoragePlannerTest";

    /** The code on the test files' photo of a shop's payment stand: an invented address, upi://pay?pa=test@invented&pn=Test%20Shop (29 x 29, # is dark). */
    public static final String[] QR = {
        "#######.#..##.#..####.#######",
        "#.....#.##.#..#...#...#.....#",
        "#.###.#..##.##.##..##.#.###.#",
        "#.###.#.#.#...####....#.###.#",
        "#.###.#..#.##..#.###..#.###.#",
        "#.....#...#.......##..#.....#",
        "#######.#.#.#.#.#.#.#.#######",
        "........#.#.#...##.#.........",
        "#.##.###.#.##.#.#####.#..#.##",
        ".....#.#.##.##....###.#.#.#.#",
        ".###..#....#..#..##.###......",
        "##.###.##..#.#....#.###..#.##",
        "##.#..##..########.#......###",
        "..#..........#####.#.##..#..#",
        "..##.####.###.#...#####...###",
        "#...#...####..#...#..#..#..#.",
        "##...####....#..#..###..#....",
        ".##.##...#.#.###....#..#..##.",
        "#..##.##....#..###.....#.##..",
        "..#.##...#..#.#.##..##..####.",
        ".#.#.###.##..#..#########.###",
        "........##..#...#...#...#...#",
        "#######.###.#.#..#..#.#.#.##.",
        "#.....#.#..#.#......#...#..##",
        "#.###.#....#...###..#####.###",
        "#.###.#.#.#.###.#...##..#.#.#",
        "#.###.#.#####.#..##..#......#",
        "#.....#..##....##.####.###.#.",
        "#######.#.#..####..#######.#."};

    /** Whether a path from the storage root (rel) is the test folder or in it. */
    public static boolean covers(String rel) { return rel.equals(NAME) || rel.startsWith(NAME + "/"); }

    /**
     * Whether path is really inside the folder root: both are resolved first ("..", links), so nothing outside can pass.
     * The folder itself does not count as inside; anything that cannot be resolved is outside.
     */
    public static boolean inside(File root, String path) {
        if (root == null || path == null || path.isEmpty()) return false;
        try {
            String r = root.getCanonicalPath(), p = new File(path).getCanonicalPath();
            return p.length() > r.length() + 1 && p.startsWith(r + File.separator);
        } catch (Exception e) { return false; }
    }
}
