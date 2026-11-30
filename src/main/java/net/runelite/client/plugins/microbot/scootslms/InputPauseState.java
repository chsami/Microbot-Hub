package net.runelite.client.plugins.microbot.scootslms;
/** Pause observation only. Never changes either native or client pause state. */
final class InputPauseState {
 static boolean globalPaused(){return net.runelite.client.plugins.microbot.Microbot.pauseAllScripts.get()
   || net.runelite.client.plugins.microbot.ScriptPauseController.isPaused();}
 static boolean effectiveArmed(boolean armed,boolean global){return armed&&!global;}
 static String reason(String nativeReason,boolean global){return global?"Microbot global scripts paused; use amber play to resume":nativeReason;}
}
