package net.runelite.client.plugins.microbot.scootslms;
import java.util.concurrent.*;
import java.util.concurrent.locks.ReentrantLock;
/** Status requests do not acquire this gate. Mutating requests remain exclusive. */
final class InputRequestGate {
 private final ReentrantLock lock=new ReentrantLock();
 boolean enter(){return lock.tryLock();}
 void leave(){lock.unlock();}
 static ExecutorService executor(){return Executors.newFixedThreadPool(3,r->{Thread t=new Thread(r,"lms-beta-3-request");t.setDaemon(true);return t;});}
}
