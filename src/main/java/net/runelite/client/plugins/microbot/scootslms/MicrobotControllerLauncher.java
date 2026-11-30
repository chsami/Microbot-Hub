package net.runelite.client.plugins.microbot.scootslms;
import java.nio.file.*;
import java.time.Instant;
public final class MicrobotControllerLauncher {
 public static Process start(Path root)throws Exception{
  Path script=root.resolve("controller/auto_pilot.py");
  java.util.List<String> command=new java.util.ArrayList<>(ScootsRuntime.python(root));
  command.addAll(java.util.List.of("-u",script.toString(),"--live","--movement","--requeue-now","--runelite-pid",Long.toString(ProcessHandle.current().pid())));
  Path logs=root.resolve("controller/controller_logs");Files.createDirectories(logs);
  Path output=logs.resolve("microbot-"+Instant.now().toString().replace(':','-')+".log");
  Process process=new ProcessBuilder(command)
   .directory(root.resolve("controller").toFile()).redirectErrorStream(true).redirectOutput(output.toFile()).start();
  process.getOutputStream().close();System.out.println("[LMS Microbot] Controller starts paused. F8 in Microbot. Log: "+output);return process;
 }
}
