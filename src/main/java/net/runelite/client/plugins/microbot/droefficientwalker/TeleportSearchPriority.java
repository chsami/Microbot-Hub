package net.runelite.client.plugins.microbot.droefficientwalker;

import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.shortestpath.Transport;
import net.runelite.client.plugins.microbot.shortestpath.TransportType;

import java.util.*;

/**
 * Graph-driven candidate ordering for bounded teleport comparisons.
 *
 * <p>Ordering only: never discards a candidate and never bypasses real requirement checks.
 * Non-overworld and cross-region destinations (e.g. TzHaar, God Wars Dungeon, Zanaris,
 * Dorgesh-Kaan, Keldagrim, Soul Wars, islands) cannot be ranked by raw 2D distance alone
 * because their coordinates sit in separate map bands. Projecting 1-2 hops backwards across
 * band- or plane-crossing transport edges automatically surfaces the real entrance hub(s)
 * from the loaded transport graph with zero hardcoded region coordinates.</p>
 */
final class TeleportSearchPriority
{
    private static final int NON_OVERWORLD_Y = 4000;
    private static final int BAND_JUMP_THRESHOLD = 400;
    private static final int ANCHOR_MATCH_RADIUS = 250;
    private static final int MAX_ANCHORS = 32;
    private static final int PLANE_MISMATCH_PENALTY = 20;
    private static final int FAIRY_RING_HOP_PENALTY = 10;

    private final WorldPoint target;
    private final List<Anchor> anchors;
    private final List<Anchor> fairyRingOrigins;

    private TeleportSearchPriority(WorldPoint target, List<Anchor> anchors, List<Anchor> fairyRingOrigins)
    {
        this.target = target;
        this.anchors = anchors;
        this.fairyRingOrigins = fairyRingOrigins;
    }

    static TeleportSearchPriority forTarget(WorldPoint target, Map<WorldPoint, Set<Transport>> transports)
    {
        if (target == null)
        {
            return new TeleportSearchPriority(null, List.of(), List.of());
        }
        if (transports == null || transports.isEmpty())
        {
            return new TeleportSearchPriority(target, List.of(new Anchor(target, 0)), List.of());
        }

        Map<Long, Anchor> discovered = new LinkedHashMap<>();
        recordAnchor(discovered, target, 0);
        if (target.getY() >= 9000)
        {
            recordAnchor(discovered, new WorldPoint(target.getX(), target.getY() - 6400, 0), 0);
        }

        List<Transport> crossLinks = new ArrayList<>();
        List<Transport> fairyRings = new ArrayList<>();
        for (Set<Transport> edges : transports.values())
        {
            if (edges == null) continue;
            for (Transport edge : edges)
            {
                if (edge == null || edge.getOrigin() == null || edge.getDestination() == null) continue;
                if (edge.getType() == TransportType.FAIRY_RING)
                {
                    fairyRings.add(edge);
                    continue;
                }
                if (TransportType.isTeleport(edge.getType(), edge.getOrigin())) continue;
                if (crossesMapBandOrPlane(edge.getOrigin(), edge.getDestination()))
                {
                    crossLinks.add(edge);
                }
            }
        }

        int hops = (target.getY() >= NON_OVERWORLD_Y || target.getPlane() > 0) ? 2 : 1;
        List<Anchor> frontier = new ArrayList<>(discovered.values());
        for (int hop = 0; hop < hops && !frontier.isEmpty() && !crossLinks.isEmpty(); hop++)
        {
            Map<Long, Anchor> nextLayer = new LinkedHashMap<>();
            for (Transport edge : crossLinks)
            {
                WorldPoint origin = edge.getOrigin();
                WorldPoint dest = edge.getDestination();
                int bestOnward = Integer.MAX_VALUE;
                for (Anchor anchor : frontier)
                {
                    if (anchor.point.getPlane() != dest.getPlane()) continue;
                    int walkToAnchor = dest.distanceTo2D(anchor.point);
                    if (walkToAnchor > ANCHOR_MATCH_RADIUS) continue;
                    long onward = (long) anchor.onwardCost + walkToAnchor + edgePenalty(edge);
                    if (onward < bestOnward) bestOnward = (int) onward;
                }
                if (bestOnward < Integer.MAX_VALUE)
                {
                    long cell = cellKey(origin);
                    Anchor existing = discovered.get(cell);
                    if (existing == null || bestOnward < existing.onwardCost)
                    {
                        recordAnchor(nextLayer, origin, bestOnward);
                    }
                }
            }
            if (nextLayer.isEmpty()) break;
            List<Anchor> added = new ArrayList<>(nextLayer.values());
            added.sort(Comparator.comparingInt(a -> a.onwardCost));
            if (added.size() > MAX_ANCHORS) added = added.subList(0, MAX_ANCHORS);
            frontier = new ArrayList<>(added.size());
            for (Anchor anchor : added)
            {
                if (recordAnchor(discovered, anchor.point, anchor.onwardCost))
                {
                    frontier.add(anchor);
                }
            }
        }

        List<Anchor> anchorList = new ArrayList<>(discovered.values());
        anchorList.sort(Comparator.comparingInt(a -> a.onwardCost));
        if (anchorList.size() > MAX_ANCHORS)
        {
            anchorList = new ArrayList<>(anchorList.subList(0, MAX_ANCHORS));
        }

        Map<Long, Anchor> ringOrigins = new LinkedHashMap<>();
        for (Transport ring : fairyRings)
        {
            int onward = distanceToAnchors(ring.getDestination(), target, anchorList);
            if (onward < Integer.MAX_VALUE / 4)
            {
                recordAnchor(ringOrigins, ring.getOrigin(), onward);
            }
        }
        List<Anchor> ringList = new ArrayList<>(ringOrigins.values());
        return new TeleportSearchPriority(target, anchorList, ringList);
    }

    int score(WorldPoint landing)
    {
        if (landing == null || target == null)
        {
            return Integer.MAX_VALUE / 4;
        }
        int best = distanceToAnchors(landing, target, anchors);
        for (Anchor ring : fairyRingOrigins)
        {
            int approach = WeightedRouteAdvisor.teleportSearchDistance(landing, ring.point);
            long hint = (long) approach + FAIRY_RING_HOP_PENALTY + ring.onwardCost;
            if (hint < best) best = (int) hint;
        }
        return best;
    }

    private static int distanceToAnchors(WorldPoint point, WorldPoint target, List<Anchor> anchors)
    {
        int best = WeightedRouteAdvisor.teleportSearchDistance(point, target);
        for (Anchor anchor : anchors)
        {
            int dist = WeightedRouteAdvisor.teleportSearchDistance(point, anchor.point);
            if (point.getPlane() != anchor.point.getPlane())
            {
                dist += PLANE_MISMATCH_PENALTY;
            }
            long total = (long) dist + anchor.onwardCost;
            if (total < best) best = (int) total;
        }
        return best;
    }

    private static boolean crossesMapBandOrPlane(WorldPoint origin, WorldPoint destination)
    {
        return origin.getPlane() != destination.getPlane()
            || Math.abs(origin.getY() - destination.getY()) >= BAND_JUMP_THRESHOLD
            || Math.abs(origin.getX() - destination.getX()) >= BAND_JUMP_THRESHOLD;
    }

    private static int edgePenalty(Transport edge)
    {
        TransportType type = edge.getType();
        if (type == TransportType.TRANSPORT || type == TransportType.AGILITY_SHORTCUT)
        {
            return Math.max(8, RouteTimeCost.transport(edge));
        }
        return Math.max(25, RouteTimeCost.transport(edge));
    }

    private static boolean recordAnchor(Map<Long, Anchor> map, WorldPoint point, int onwardCost)
    {
        long key = cellKey(point);
        Anchor existing = map.get(key);
        if (existing == null || onwardCost < existing.onwardCost)
        {
            map.put(key, new Anchor(point, onwardCost));
            return true;
        }
        return false;
    }

    private static long cellKey(WorldPoint point)
    {
        // Collapse adjacent tiles at the same cave/ladder entrance into one coarse 8x8 anchor cell.
        return (((long) point.getPlane()) << 40)
            | (((long) (point.getX() >> 3)) << 20)
            | ((long) (point.getY() >> 3) & 0xFFFFFL);
    }

    private static final class Anchor
    {
        final WorldPoint point;
        final int onwardCost;

        Anchor(WorldPoint point, int onwardCost)
        {
            this.point = point;
            this.onwardCost = onwardCost;
        }
    }
}
