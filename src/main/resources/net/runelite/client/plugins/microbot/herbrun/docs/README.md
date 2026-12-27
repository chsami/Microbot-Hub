# Herbrun Plugin

The **Herbrun Plugin** is a RuneLite plugin for the Microbot framework that automates herb farming runs in Old School RuneScape (OSRS). It is designed to help players efficiently manage and complete herb runs by automating patch navigation, planting, composting, and harvesting.

---

## Features

- **Automated Herb Runs:** Automatically travels to all configured herb patches, plants seeds, applies compost, and harvests grown herbs.
- **Customizable Patch Selection:** Choose which herb patches to include in your run.
- **Compost Support:** Select the type of compost (regular, super, or ultra) to use on each patch.
- **Seed Selection:** Configure which herb seeds to plant at each patch.
- **Overlay Display:** Shows real-time status and progress of your herb run in an in-game overlay.
- **Safe Start/Stop:** Easily start or stop the script from the sidebar panel.

---

## How It Works

1. **Configure:** Set your preferences in the plugin configuration (patches, compost type, seed type, etc.).
2. **Start:** Enable the plugin and start the script from the sidebar.
3. **Automate:** The script will:
    - Travel to each selected herb patch
    - Apply the chosen compost
    - Plant the selected herb seed
    - Harvest herbs when grown
    - Display current status in the overlay
4. **Stop:** You can stop the script at any time from the panel.

---

## Requirements

- Microbot RuneLite client
- Required seeds, compost, and teleport items for your chosen patches
- Weiss patch needs Making Friends with My Arm; Trollheim patch needs My Arm's Big Adventure (the patch is skipped automatically if the quest is not done)
- A patch the walker cannot reach after 3 tries is skipped and the run continues with the other patches

---

## Changelog
### 1.2.10
- With Allotment Seed Type on Best available, leftover seeds (1 or 2 of a type) no longer cause the remaining allotments to be skipped. The next best seed is planted instead.
- With Best available, auto banking now counts only full sets of 3 seeds of the same type. If that is not enough for all your locations, the run stops at the bank unless Allow Partial Runs is on.
- When an allotment patch is skipped for lack of seeds, the log now names the location, the seeds needed and what you can change.

### 1.2.6
- Farming Guild allotments and flower patch are now included when Enable Farming Guild Patch is on. With Allotments or Flowers enabled, auto banking now withdraws seeds for the guild too (6 more allotment seeds and 1 more flower seed).
- When the bank is short on allotment or flower seeds, the log now shows how many are needed, which locations they are for, and what you can change.

---

## Disclaimer

- This plugin is for educational and research purposes only.
- Use at your own risk. Automation may violate the OSRS game rules and could result in account penalties.
- The developers are not responsible for any consequences resulting from the use of this plugin.

---

## Feedback

For issues or suggestions, please open an issue or contribute via the Microbot Hub repository.