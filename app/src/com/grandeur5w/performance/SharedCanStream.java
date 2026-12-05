package com.grandeur5w.performance;

import android.os.SystemClock;
import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.JSONObject;

/** One process-wide input-only socket/decoder. Subscribers perform only bounded in-memory work. */
final class SharedCanStream {

  interface Sink {
    void frame(long connection, HscanFrameDecoder.Frame value);
    void lost(long connection, String why);
  }

  private static final Object LOCK = new Object();
  private static final ArrayList<Subscription> clients =
    new ArrayList<Subscription>();
  private static Thread worker;
  private static long nextConnection;
  private static volatile SocketCapture current;

  static final class Subscription {

    final Sink sink;
    final String name;
    private final AtomicBoolean active = new AtomicBoolean(true);

    Subscription(String n, Sink s) {
      name = n;
      sink = s;
    }

    void close() {
      if (active.getAndSet(false)) synchronized (LOCK) {
        clients.remove(this);
      }
    }

    boolean active() {
      return active.get();
    }

    void frame(long id, HscanFrameDecoder.Frame frame) {
      if (active.get()) try {
        sink.frame(id, frame);
      } catch (RuntimeException e) {
        fail(id, "subscriber_exception");
      }
    }

    void fail(long id, String reason) {
      if (active.get()) try {
        sink.lost(id, reason);
      } catch (RuntimeException ignored) {}
    }
  }

  static Subscription subscribe(String name, Sink sink) {
    if (sink == null) throw new IllegalArgumentException("sink");
    synchronized (LOCK) {
      Subscription value = new Subscription(name, sink);
      clients.add(value);
      if (worker == null) {
        worker = new Thread(
          new Runnable() {
            public void run() {
              loop();
            }
          },
          "v039-shared-can-parser"
        );
        try {
          worker.start();
        } catch (RuntimeException e) {
          worker = null;
          clients.remove(value);
          throw e;
        } catch (Error e) {
          worker = null;
          clients.remove(value);
          throw e;
        }
      }
      return value;
    }
  }

  private static boolean needed() {
    synchronized (LOCK) {
      return !clients.isEmpty();
    }
  }

  private static Subscription[] snapshot() {
    synchronized (LOCK) {
      return clients.toArray(new Subscription[clients.size()]);
    }
  }

  private static void pause(long ms) throws InterruptedException {
    long until = SystemClock.elapsedRealtimeNanos() + ms * 1000000L;
    while (needed() && SystemClock.elapsedRealtimeNanos() < until)
      Thread.sleep(Math.min(ms, 25));
  }

  private static void loop() {
    try {
      while (needed()) {
        final long id;
        synchronized (LOCK) {
          id = ++nextConnection;
        }
        AtomicBoolean owner = new AtomicBoolean(true);
        SocketCapture socket = new SocketCapture(owner);
        current = socket;
        HscanFrameDecoder parser = new HscanFrameDecoder(
          false,
          new CanFrameRouter(
            new CanFrameRouter.Sink() {
              public void frame(HscanFrameDecoder.Frame frame) {
                for (Subscription s : snapshot()) s.frame(id, frame);
              }
            }
          )
        );
        String reason = "no_subscribers";
        try {
          if (!socket.start()) throw new IllegalStateException(
            "socket_lease_busy"
          );
          ModeTrace.event(
            "shared_can_open",
            ModeTrace.info(
              "connection",
              id,
              "subscribers",
              snapshot().length,
              "additional_socket_per_subscriber",
              false
            )
          );
          while (needed() && !socket.stopped()) {
            int consumed = 0;
            for (
              int i = 0;
              i < SocketCapture.QUEUE_CAPACITY && needed() && !socket.stopped();
              i++
            ) {
              SocketCapture.Chunk chunk = socket.poll();
              if (chunk == null) break;
              consumed++;
              if (
                !parser.feed(
                  chunk.bytes,
                  0,
                  chunk.bytes.length,
                  chunk.arrivalNs
                )
              ) {
                socket.close("parser_buffer_rejection");
                break;
              }
            }
            if (consumed == 0) Thread.sleep(5);
          }
          if (socket.stopped()) reason = "socket_closed";
        } catch (InterruptedException e) {
          Thread.currentThread().interrupt();
          reason = "interrupted";
        } catch (Exception e) {
          reason = e.getClass().getSimpleName();
        } finally {
          owner.set(false);
          for (Subscription s : snapshot()) s.fail(id, reason);
          socket.close(reason);
          socket.awaitClosed();
          socket.discardPending();
          parser.gap();
          current = null;
          ModeTrace.event(
            "shared_can_closed",
            ModeTrace.info(
              "connection",
              id,
              "reason",
              reason,
              "socket",
              socket.stats()
            )
          );
        }
        if (Thread.currentThread().isInterrupted()) break;
        if (needed()) pause(1000);
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    } finally {
      synchronized (LOCK) {
        worker = null;
        if (!clients.isEmpty()) {
          // A subscriber can arrive while the last reader is closing. Start only after cleanup.
          worker = new Thread(
            new Runnable() {
              public void run() {
                loop();
              }
            },
            "v039-shared-can-parser"
          );
          worker.start();
        }
      }
    }
  }

  static JSONObject stats() {
    SocketCapture s = current;
    return ModeTrace.info(
      "subscribers",
      snapshot().length,
      "worker_active",
      working(),
      "automatic_reconnect_while_subscribed",
      true,
      "socket",
      s == null ? JSONObject.NULL : s.stats()
    );
  }

  static boolean working() {
    synchronized (LOCK) {
      return worker != null;
    }
  }
}
