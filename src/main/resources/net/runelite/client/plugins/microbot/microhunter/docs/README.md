# AutoHunter

Builds and maintains a compact box-trap layout, filling the Hunter-level trap quota before normal maintenance. Traps are reset in place and their complete rebuild is confirmed before the next interaction. Fallen traps are recovered.

Gameplay testing has covered red chinchompas only. Other box trapping should work with the right setup: start in a suitable area with box traps in inventory and leave **Center on best spawn** off. Spawn centering recognizes red chinchompas only; if no respawn tile is seen within about 40 seconds of arriving on a world, or the best spawn tile is blocked, the layout is built around the initial session tile instead. The extra Wilderness trap is not supported.

Pick up any box traps you laid by hand before starting. The script does not adopt them, so they still count toward your Hunter trap limit.

The initial session tile remains the placement origin across login and world changes. Hunting radius bounds placement, spawn candidates, and competing-hunter scans. Optional occupied-world avoidance scans after login, ignores box traps you laid yourself on the world where you started the script (never on a world it hops to), and selects eligible worlds in the configured World region. Select a nearby region for lower ping and more responsive trap interactions. The default region is United Kingdom; choose your preferred region before enabling world avoidance.

Prepared trap hovering follows the trap during player movement. Config tooltips explain reaction delays and mouse behavior. Before a scheduled break, owned caught traps are checked, other deployed traps dismantled, and fallen traps taken before releasing the Break Handler lock.

Requires a Microbot client exposing the existing Hunter plugin through its public dependency module. The client companion change must ship before this Hub update is released.
