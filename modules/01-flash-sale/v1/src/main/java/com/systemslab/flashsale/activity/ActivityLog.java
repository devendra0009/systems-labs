package com.systemslab.flashsale.activity;

import com.systemslab.flashsale.config.FlashSaleProperties;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.atomic.AtomicLong;

@Component
public class ActivityLog {

  private static final int MAX = 300;

  private final AtomicLong seq = new AtomicLong();
  private final ConcurrentLinkedDeque<ActivityEvent> events = new ConcurrentLinkedDeque<>();
  private final String instanceId;

  public ActivityLog(FlashSaleProperties props) {
    this.instanceId =
        props.instanceId() == null || props.instanceId().isBlank() ? "local" : props.instanceId();
  }

  public void record(
      String labVersion,
      String kind,
      String message,
      String productId,
      String client,
      UUID reservationId) {
    ActivityEvent event =
        ActivityEvent.of(
            seq.incrementAndGet(),
            labVersion,
            kind,
            message,
            productId,
            client,
            reservationId,
            instanceId);
    events.addFirst(event);
    while (events.size() > MAX) {
      events.pollLast();
    }
  }

  public List<ActivityEvent> since(long afterId, int limit, String labVersionFilter) {
    int cap = Math.min(Math.max(limit, 1), MAX);
    List<ActivityEvent> out = new ArrayList<>();
    for (ActivityEvent e : events) {
      if (e.id() <= afterId) {
        break;
      }
      if (labVersionFilter != null
          && !labVersionFilter.isBlank()
          && !labVersionFilter.equals("-")
          && !labVersionFilter.equalsIgnoreCase(e.labVersion())) {
        continue;
      }
      out.add(e);
      if (out.size() >= cap) {
        break;
      }
    }
    return out;
  }
}
