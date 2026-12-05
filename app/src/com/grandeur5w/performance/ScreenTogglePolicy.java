package com.grandeur5w.performance;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** One admitted screen command, durable deduplication, no command replay. */
final class ScreenTogglePolicy {

  static final int CURRENT = 0,
    QUEUED = 1,
    OPEN_REQUESTED = 2,
    HIDDEN = 3,
    DUPLICATE = 4,
    STALE = 5,
    BUSY = 6,
    INVALID = 7,
    FAILED = 8,
    UNKNOWN_REQUEST = 9;
  static final long TTL_MS = 1000;

  interface Store {
    String read();
    boolean write(String journal);
  }

  private final Store store;
  private final LinkedHashMap<String, Integer> records = new LinkedHashMap<
    String,
    Integer
  >();
  private String pending;

  ScreenTogglePolicy(Store s) {
    store = s;
    String text = s.read();
    if (text != null) for (String row : text.split("\n")) {
      String[] pair = row.split(":", -1);
      if (pair.length == 2 && validId(pair[0])) try {
        int status = Integer.parseInt(pair[1]);
        if (status >= QUEUED && status <= FAILED) records.put(
          pair[0],
          status == QUEUED ? FAILED : status
        );
      } catch (NumberFormatException ignored) {}
    }
    trim();
  }

  static boolean validId(String id) {
    if (id == null || id.length() != 36) return false;
    try {
      return UUID.fromString(id).toString().equals(id);
    } catch (IllegalArgumentException e) {
      return false;
    }
  }

  static boolean fresh(long issued, long now) {
    return issued >= 0 && now >= issued && now - issued <= TTL_MS;
  }

  synchronized int accept(
    String id,
    long issued,
    long now,
    boolean transitioning
  ) {
    if (!validId(id)) return INVALID;
    if (records.containsKey(id)) return DUPLICATE;
    if (!fresh(issued, now)) return STALE;
    if (pending != null || transitioning) return BUSY;
    records.put(id, QUEUED);
    trim();
    if (!store.write(journal())) {
      records.put(id, FAILED);
      return FAILED;
    }
    pending = id;
    return QUEUED;
  }

  synchronized boolean pending(String id) {
    return id != null && id.equals(pending);
  }

  synchronized void finish(String id, int result) {
    if (!pending(id)) return;
    records.put(id, result);
    pending = null;
    store.write(journal());
  }

  synchronized void failTransition(String id) {
    Integer status = records.get(id);
    if (
      status == null || (status != QUEUED && status != OPEN_REQUESTED)
    ) return;
    records.put(id, FAILED);
    if (pending(id)) pending = null;
    store.write(journal());
  }

  synchronized void cancel() {
    if (pending != null) finish(pending, FAILED);
  }

  synchronized int query(String id) {
    if (id != null && id.length() == 0) return CURRENT;
    if (!validId(id)) return INVALID;
    Integer value = records.get(id);
    return value == null ? UNKNOWN_REQUEST : value.intValue();
  }

  private void trim() {
    while (records.size() > 32)
      records.remove(records.keySet().iterator().next());
  }

  private String journal() {
    StringBuilder out = new StringBuilder();
    for (Map.Entry<String, Integer> e : records.entrySet())
      out.append(e.getKey()).append(':').append(e.getValue()).append('\n');
    return out.toString();
  }
}
