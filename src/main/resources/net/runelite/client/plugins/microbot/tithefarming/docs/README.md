# TitheFarming Plugin

## Overview

The TitheFarming plugin automates the Tithe Farm minigame in Old School RuneScape using the Microbot framework. It efficiently plants, waters, and harvests crops, manages inventory, and optimizes farming runs for maximum points and experience.

![img.png](assets/img.png)

## Features!

- **Automated Planting:** Plants seeds in the correct plots following the optimal pattern.
- **Watering Crops:** Automatically waters crops at the right intervals to prevent them from dying.
- **Harvesting:** Harvests fully grown crops and deposits them in the sack.
- **Inventory Management:** Handles seed, watering can, and crop inventory, including refilling watering cans when needed.
- **Movement Automation:** Navigates between plots and the deposit sack efficiently.
- **Error Handling:** Detects and recovers from common issues such as missing seeds or watering cans.
- **Configurable Options:** Allows customization of seed type, number of plots, and other farming preferences.

## How It Works

1. **Initialization:** Checks for required items (seeds, watering can) and sets up the initial state.
2. **Planting Phase:** Moves to each plot and plants seeds according to the configured pattern.
3. **Watering Phase:** Waters crops in patch order. While planting, it only stops to water when a dry plant is about to grow, waters the dry plants from there to the last planted patch, and goes back to planting. While the next patch in the lane is still growing, it waters or harvests the nearest plant that needs it instead of walking to that patch to wait. A patch harvested early stays empty until the next round. The overlay keeps showing PLANTING_SEEDS until the lane is full, also while it waters or harvests.
4. **Harvesting Phase:** Harvests ripe crops in patch order and deposits them in the sack.
5. **Loop:** Repeats the process for continuous farming runs.

## Requirements

- Appropriate farming level for the selected seed.
- Seeds and a watering can in inventory.
- Access to the Tithe Farm minigame area.

## Configuration

- **Tithe farm lanes:** Choose which lane pair to farm (or randomize).
- **Use 16 plants:** Plant 16 patches instead of the lane's 19-20 by leaving its short extra column empty (fewer dead plants when timing is tight). Applies from the next round.
- **Store fruit threshold:** How many fruits to hold before depositing in the sack.
- **Gricoller's can refill threshold:** Percentage at which to refill Gricoller's can.
- **Sleep timings:** Optional delays after plant / water / harvest (defaults are usually fine).
- **Enable Antiban:** Optional natural mouse / antiban features.
- **Debug / Overlay:** Optional debugger and overlay.

## Usage

1. Place the plugin in the Microbot plugins directory.
2. Configure your preferences in the plugin settings.
3. Start the plugin from the Microbot interface.
4. The script will take over and automate the Tithe Farm minigame.

## Notes

- The plugin is designed for efficiency and reliability but may require occasional supervision.
- Ensure you have enough seeds and a watering can before starting.
- On full 19-20 patch lanes the script may stop planting to walk back and water the first patches before the lane is full. This keeps them alive. Turn on 'Use 16 plants' to reduce this.
- Use responsibly and in accordance with game rules.

---

For questions or issues, please contact the Microbot development team or refer to