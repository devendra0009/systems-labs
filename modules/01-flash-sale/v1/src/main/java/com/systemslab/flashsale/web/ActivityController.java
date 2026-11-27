package com.systemslab.flashsale.web;

import com.systemslab.flashsale.activity.ActivityEvent;
import com.systemslab.flashsale.activity.ActivityLog;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/activity")
public class ActivityController {

  private final ActivityLog activityLog;

  public ActivityController(ActivityLog activityLog) {
    this.activityLog = activityLog;
  }

  @GetMapping
  public Map<String, Object> feed(
      @RequestParam(defaultValue = "0") long afterId,
      @RequestParam(defaultValue = "80") int limit,
      @RequestParam(required = false) String version) {
    List<ActivityEvent> events = activityLog.since(afterId, limit, version);
    return Map.of("events", events);
  }
}
