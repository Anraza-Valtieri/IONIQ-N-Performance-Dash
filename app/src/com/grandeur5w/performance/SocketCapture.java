package com.grandeur5w.performance;

import android.net.Credentials;
import android.net.LocalSocket;
import android.net.LocalSocketAddress;
import android.os.SystemClock;
import java.io.InputStream;
import java.util.Arrays;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.JSONObject;

/** One input-only socket. Reader never parses, logs, waits for UI, or writes to peer. */
public final class SocketCapture {

  public static final int CHUNK_BYTES = 4096,
    QUEUE_CAPACITY = 32;
  private static final AtomicBoolean READER_LEASE = new AtomicBoolean();

  public static final class Chunk {

    public final byte[] bytes;
    public final long index, arrivalNs;

    Chunk(byte[] data, long index, long arrival) {
      bytes = data;
      this.index = index;
      arrivalNs = arrival;
    }
  }

  private final ArrayBlockingQueue<Chunk> queue = new ArrayBlockingQueue<Chunk>(
    QUEUE_CAPACITY
  );
  private final AtomicBoolean stopped = new AtomicBoolean();
  private final Object queueGate = new Object();
  private boolean queueClosed;
  private long accepted, dropped, bytes, positiveReads, readAttempts, acceptedBytes, droppedBytes;
  private long stoppedChunks, stoppedBytes, polled, polledBytes, pendingDiscarded, pendingDiscardedBytes, partialTimeouts;
  private volatile LocalSocket socket;
  private volatile Thread reader, watchdog;
  private volatile String status = "not_started",
    reason = "none",
    error = "";
  private volatile long startedNs, lastReadNs, connectedNs;
  private volatile int peerUid = -1,
    peerGid = -1,
    peerPid = -1;
  private final AtomicBoolean ownerActive;

  public SocketCapture(AtomicBoolean owner) {
    if (owner == null) throw new IllegalArgumentException("Owner token");
    ownerActive = owner;
  }

  public static boolean readerActive() {
    return READER_LEASE.get();
  }

  public boolean start() {
    if (stopped.get() || !READER_LEASE.compareAndSet(false, true)) {
      status = "reader_lease_busy_or_stopped";
      return false;
    }
    startedNs = SystemClock.elapsedRealtimeNanos();
    status = "connecting";
    try {
      reader = new Thread(
        new Runnable() {
          public void run() {
            readLoop();
          }
        },
        "v039-hscan-input-only"
      );
      watchdog = new Thread(
        new Runnable() {
          public void run() {
            watch();
          }
        },
        "v039-hscan-close-watchdog"
      );
      reader.start();
      watchdog.start();
      return true;
    } catch (Throwable e) {
      close("thread_start_error");
      if (
        reader == null || reader.getState() == Thread.State.NEW
      ) READER_LEASE.set(false);
      throw e;
    }
  }

  private void readLoop() {
    try {
      LocalSocket local = new LocalSocket();
      socket = local;
      if (stopped.get() || !ownerActive.get()) {
        close("owner_inactive");
        return;
      }
      local.connect(
        new LocalSocketAddress(
          "hscan_mux",
          LocalSocketAddress.Namespace.ABSTRACT
        )
      );
      if (stopped.get() || !ownerActive.get()) {
        close("owner_inactive");
        return;
      }
      // API19: connect creates the descriptor before socket options are applied.
      local.setSoTimeout(250);
      connectedNs = SystemClock.elapsedRealtimeNanos();
      lastReadNs = connectedNs;
      try {
        Credentials p = local.getPeerCredentials();
        peerUid = p.getUid();
        peerGid = p.getGid();
        peerPid = p.getPid();
      } catch (Exception ignored) {
        /* Permission to read peer identity is separate from data. */
      }
      status = "connected_input_only";
      InputStream input = local.getInputStream();
      byte[] buffer = new byte[CHUNK_BYTES];
      int emptyReads = 0;
      while (!stopped.get()) {
        int n;
        synchronized (queueGate) {
          readAttempts++;
        }
        try {
          n = input.read(buffer);
        } catch (java.io.InterruptedIOException timeout) {
          n = timeout.bytesTransferred;
          if (n < 0 || n > buffer.length) {
            close("invalid_partial_timeout_length");
            break;
          }
          if (n == 0) continue;
          synchronized (queueGate) {
            partialTimeouts++;
          }
        }
        if (n < 0) {
          close("peer_eof");
          break;
        }
        if (n == 0) {
          if (++emptyReads > 8) close("empty_read_limit");
          continue;
        }
        if (n > buffer.length) {
          close("invalid_read_length");
          break;
        }
        emptyReads = 0;
        long arrival = SystemClock.elapsedRealtimeNanos();
        lastReadNs = arrival;
        String closeReason = null;
        synchronized (queueGate) {
          long index = ++positiveReads;
          bytes += n;
          if (stopped.get() || queueClosed) {
            stoppedChunks++;
            stoppedBytes += n;
          } else if (
            !queue.offer(new Chunk(Arrays.copyOf(buffer, n), index, arrival))
          ) {
            dropped++;
            droppedBytes += n;
            closeReason = "consumer_queue_full";
          } else {
            accepted++;
            acceptedBytes += n;
          }
        }
        if (closeReason != null) {
          close(closeReason);
          break;
        }
      }
    } catch (Exception e) {
      if (!stopped.get()) {
        error = e.getClass().getSimpleName() + ":" + bounded(e.getMessage());
        close("connect_or_read_error");
      }
    } finally {
      close("reader_end");
      status = "closed";
      READER_LEASE.set(false);
    }
  }

  private void watch() {
    while (!stopped.get()) {
      if (!ownerActive.get()) {
        close("owner_inactive");
        break;
      }
      long now = SystemClock.elapsedRealtimeNanos();
      if (connectedNs == 0 && now - startedNs > 3000000000L) {
        close("connect_timeout");
        break;
      }
      if (connectedNs > 0 && now - lastReadNs > 2000000000L) {
        close("no_data_timeout");
        break;
      }
      try {
        Thread.sleep(50);
      } catch (InterruptedException e) {
        close("watchdog_interrupted");
        break;
      }
    }
  }

  public void close(String why) {
    synchronized (queueGate) {
      if (stopped.compareAndSet(false, true)) reason = why;
    }
    LocalSocket current = socket;
    if (current != null) try {
      current.close();
    } catch (Exception ignored) {}
  }

  public Chunk poll() {
    synchronized (queueGate) {
      Chunk c = queue.poll();
      if (c != null) {
        polled++;
        polledBytes += c.bytes.length;
      }
      return c;
    }
  }

  public boolean stopped() {
    return stopped.get();
  }

  public void awaitClosed() {
    Thread t = reader;
    if (t != null && t != Thread.currentThread()) try {
      t.join(1000);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  /** Call only after close/await; queued chunks are never concatenated across sessions. */
  public int discardPending() {
    synchronized (queueGate) {
      queueClosed = true;
      int n = 0;
      Chunk c;
      while ((c = queue.poll()) != null) {
        n++;
        pendingDiscarded++;
        pendingDiscardedBytes += c.bytes.length;
      }
      return n;
    }
  }

  public JSONObject stats() {
    JSONObject j = new JSONObject();
    put(j, "status", status);
    put(j, "reason", reason);
    put(j, "error", error);
    put(j, "connected_ns", connectedNs);
    put(j, "last_read_ns", lastReadNs);
    put(j, "peer_uid", peerUid);
    put(j, "peer_gid", peerGid);
    put(j, "peer_pid", peerPid);
    put(j, "application_write_bytes", 0);
    synchronized (queueGate) {
      boolean alive = reader != null && reader.isAlive();
      put(j, "reader_alive", alive);
      put(j, "counts_stable", stopped.get() && !alive);
      put(j, "reader_lease_active", READER_LEASE.get());
      put(j, "read_attempts", readAttempts);
      put(j, "positive_reads", positiveReads);
      put(j, "partial_timeouts", partialTimeouts);
      put(j, "wire_bytes_read", bytes);
      put(j, "chunks_accepted", accepted);
      put(j, "accepted_bytes", acceptedBytes);
      put(j, "chunks_dropped", dropped);
      put(j, "dropped_bytes", droppedBytes);
      put(j, "stopped_after_read_chunks", stoppedChunks);
      put(j, "stopped_after_read_bytes", stoppedBytes);
      put(j, "chunks_polled", polled);
      put(j, "polled_bytes", polledBytes);
      put(j, "chunks_pending_discarded", pendingDiscarded);
      put(j, "pending_discarded_bytes", pendingDiscardedBytes);
      put(j, "chunks_pending", queue.size());
      put(j, "queue_closed", queueClosed);
      put(
        j,
        "positive_read_ledger_matches",
        positiveReads == accepted + dropped + stoppedChunks
      );
      put(
        j,
        "wire_byte_ledger_matches",
        bytes == acceptedBytes + droppedBytes + stoppedBytes
      );
      put(
        j,
        "accepted_chunk_ledger_matches",
        accepted == polled + queue.size() + pendingDiscarded
      );
    }
    put(j, "queue_capacity", QUEUE_CAPACITY);
    put(j, "read_chunk_max", CHUNK_BYTES);
    put(j, "no_automatic_reconnect", true);
    return j;
  }

  private static String bounded(String s) {
    if (s == null) return "";
    s = s.replace('\n', ' ').replace('\r', ' ');
    return s.length() > 160 ? s.substring(0, 160) : s;
  }

  private static void put(JSONObject j, String key, Object value) {
    try {
      j.put(key, value);
    } catch (Exception ignored) {}
  }
}
