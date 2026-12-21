package com.globalisor.backend.controller;

import com.globalisor.backend.model.Task;
import com.globalisor.backend.security.TenantContext;
import com.globalisor.backend.service.TaskService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/tasks")
public class TaskController {

    @Autowired
    private TaskService taskService;

    @Autowired(required = false)
    private HttpServletRequest httpServletRequest;

    @GetMapping
    public ResponseEntity<List<Task>> getAllTasks(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String priority,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String clientId,
            @RequestParam(required = false) String companyName,
            @RequestParam(required = false) String assignedToId,
            @RequestParam(required = false) String taskScope,
            @RequestParam(required = false) Boolean isInternal,
            @RequestParam(required = false) Integer completedDays
    ) {
        String activeTenant = TenantContext.resolveTenantId(httpServletRequest);
        List<Task> tasks = taskService.getAllTasks(status, priority, category, clientId, companyName, assignedToId, taskScope, isInternal, completedDays)
                .stream()
                .filter(t -> TenantContext.matchesTenant(t.getTenantId(), activeTenant))
                .collect(Collectors.toList());
        return ResponseEntity.ok(tasks);
    }

    @GetMapping("/form-options")
    public ResponseEntity<Map<String, Object>> getTaskFormOptions() {
        String activeTenant = TenantContext.resolveTenantId(httpServletRequest);
        return ResponseEntity.ok(taskService.getTaskFormOptions(activeTenant));
    }

    private boolean isAllowedForTenant(Task task) {
        String activeTenant = TenantContext.resolveTenantId(httpServletRequest);
        return TenantContext.matchesTenant(task.getTenantId(), activeTenant);
    }

    private ResponseEntity<?> crossTenantForbidden() {
        return ResponseEntity.status(403).body(Map.of("success", false, "error", "Forbidden: Cross-tenant access denied"));
    }

    @GetMapping("/{id}")
    public ResponseEntity<?> getTaskById(@PathVariable String id) {
        Optional<Task> opt = taskService.getTaskById(id);
        if (opt.isEmpty()) return ResponseEntity.notFound().build();
        if (!isAllowedForTenant(opt.get())) return crossTenantForbidden();
        return ResponseEntity.ok(opt.get());
    }

    @GetMapping("/ticket/{ticketNumber}")
    public ResponseEntity<?> getTaskByTicketNumber(@PathVariable String ticketNumber) {
        Optional<Task> opt = taskService.getTaskByTicketNumber(ticketNumber);
        if (opt.isEmpty()) return ResponseEntity.notFound().build();
        if (!isAllowedForTenant(opt.get())) return crossTenantForbidden();
        return ResponseEntity.ok(opt.get());
    }

    @PostMapping
    public ResponseEntity<Task> createTask(@RequestBody Task task) {
        task.setTenantId(TenantContext.resolveTenantId(httpServletRequest));
        Task created = taskService.createTask(task);
        return ResponseEntity.ok(created);
    }

    @PutMapping("/{id}")
    public ResponseEntity<?> updateTask(@PathVariable String id, @RequestBody Task task) {
        Optional<Task> existing = taskService.getTaskById(id);
        if (existing.isPresent() && !isAllowedForTenant(existing.get())) return crossTenantForbidden();
        Task updated = taskService.updateTask(id, task);
        return ResponseEntity.ok(updated);
    }

    @PutMapping("/{id}/assign")
    public ResponseEntity<?> assignTask(
            @PathVariable String id,
            @RequestBody Map<String, Object> payload
    ) {
        Optional<Task> existing = taskService.getTaskById(id);
        if (existing.isPresent() && !isAllowedForTenant(existing.get())) return crossTenantForbidden();
        Task.UserRef assignee = null;
        if (payload.containsKey("assignee") && payload.get("assignee") != null) {
            Map<String, Object> map = (Map<String, Object>) payload.get("assignee");
            assignee = Task.UserRef.builder()
                    .id((String) map.get("id"))
                    .name((String) map.get("name"))
                    .email((String) map.get("email"))
                    .role((String) map.get("role"))
                    .avatar((String) map.get("avatar"))
                    .build();
        }
        String performedBy = (String) payload.getOrDefault("performedBy", "Admin");
        String performedByRole = (String) payload.getOrDefault("performedByRole", "ADMIN");

        Task updated = taskService.assignTask(id, assignee, performedBy, performedByRole);
        return ResponseEntity.ok(updated);
    }

    @PutMapping("/{id}/handover")
    public ResponseEntity<?> handoverTask(
            @PathVariable String id,
            @RequestBody Map<String, Object> payload
    ) {
        Optional<Task> existing = taskService.getTaskById(id);
        if (existing.isPresent() && !isAllowedForTenant(existing.get())) return crossTenantForbidden();
        Task.UserRef assignee = null;
        if (payload.containsKey("assignee") && payload.get("assignee") != null) {
            Map<String, Object> map = (Map<String, Object>) payload.get("assignee");
            assignee = Task.UserRef.builder()
                    .id((String) map.get("id"))
                    .name((String) map.get("name"))
                    .email((String) map.get("email"))
                    .role((String) map.get("role"))
                    .avatar((String) map.get("avatar"))
                    .build();
        }
        String status = (String) payload.get("status");
        String completedWork = (String) payload.get("completedWork");
        String nextSteps = (String) payload.get("nextSteps");
        String performedBy = (String) payload.getOrDefault("performedBy", "Staff");
        String performedByRole = (String) payload.getOrDefault("performedByRole", "STAFF");

        Task updated = taskService.handoverTask(id, assignee, status, completedWork, nextSteps, performedBy, performedByRole);
        return ResponseEntity.ok(updated);
    }

    @PutMapping("/{id}/status")
    public ResponseEntity<?> updateStatus(
            @PathVariable String id,
            @RequestBody Map<String, Object> payload
    ) {
        Optional<Task> existing = taskService.getTaskById(id);
        if (existing.isPresent() && !isAllowedForTenant(existing.get())) return crossTenantForbidden();
        String status = (String) payload.get("status");
        String resolutionNotes = (String) payload.get("resolutionNotes");
        String performedBy = (String) payload.getOrDefault("performedBy", "Staff");
        String performedByRole = (String) payload.getOrDefault("performedByRole", "STAFF");

        Task updated = taskService.updateStatus(id, status, resolutionNotes, performedBy, performedByRole);
        return ResponseEntity.ok(updated);
    }

    @PutMapping("/{id}/priority")
    public ResponseEntity<Task> updatePriority(
            @PathVariable String id,
            @RequestBody Map<String, Object> payload
    ) {
        String priority = (String) payload.get("priority");
        String performedBy = (String) payload.getOrDefault("performedBy", "Staff Specialist");
        String performedByRole = (String) payload.getOrDefault("performedByRole", "STAFF");

        Task updated = taskService.updatePriority(id, priority, performedBy, performedByRole);
        return ResponseEntity.ok(updated);
    }

    @PostMapping("/{id}/comments")
    public ResponseEntity<Task> addComment(
            @PathVariable String id,
            @RequestBody Task.Comment comment
    ) {
        Task updated = taskService.addComment(id, comment);
        return ResponseEntity.ok(updated);
    }

    @GetMapping("/stats")
    public ResponseEntity<Map<String, Object>> getTaskStats() {
        String activeTenant = TenantContext.resolveTenantId(httpServletRequest);
        if ("globalisor".equalsIgnoreCase(activeTenant)) {
            return ResponseEntity.ok(taskService.getTaskStats());
        }
        List<Task> tenantTasks = taskService.getAllTasks(null, null, null, null, null, null, null, null, null)
                .stream()
                .filter(t -> TenantContext.matchesTenant(t.getTenantId(), activeTenant))
                .collect(Collectors.toList());
        Map<String, Object> stats = new HashMap<>();
        long total = tenantTasks.size();
        long pending = tenantTasks.stream().filter(t -> "PENDING".equalsIgnoreCase(t.getStatus()) || "ASSIGNED".equalsIgnoreCase(t.getStatus())).count();
        long inProgress = tenantTasks.stream().filter(t -> "IN_PROGRESS".equalsIgnoreCase(t.getStatus()) || "UNDER_REVIEW".equalsIgnoreCase(t.getStatus())).count();
        long completed = tenantTasks.stream().filter(t -> "COMPLETED".equalsIgnoreCase(t.getStatus()) || "RESOLVED".equalsIgnoreCase(t.getStatus())).count();
        long urgent = tenantTasks.stream().filter(t -> "URGENT".equalsIgnoreCase(t.getPriority()) || "HIGH".equalsIgnoreCase(t.getPriority())).count();
        stats.put("total", total);
        stats.put("pending", pending);
        stats.put("inProgress", inProgress);
        stats.put("completed", completed);
        stats.put("urgent", urgent);
        return ResponseEntity.ok(stats);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<?> deleteTask(@PathVariable String id) {
        Optional<Task> existing = taskService.getTaskById(id);
        if (existing.isPresent() && !isAllowedForTenant(existing.get())) return crossTenantForbidden();
        taskService.deleteTask(id);
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/{id}/reminder")
    public ResponseEntity<Task> setReminder(
            @PathVariable String id,
            @RequestBody Map<String, Object> payload
    ) {
        String reminderDateTime = (String) payload.get("reminderDateTime");
        String reminderNote = (String) payload.get("reminderNote");
        String performedBy = (String) payload.getOrDefault("performedBy", "Staff");
        String performedByRole = (String) payload.getOrDefault("performedByRole", "STAFF");

        Task.UserRef reminderAssignedTo = extractUserRefFromPayload(payload, "reminderAssignedTo");

        return ResponseEntity.ok(taskService.setReminder(id, reminderDateTime, reminderNote, reminderAssignedTo, performedBy, performedByRole));
    }

    @PutMapping("/{id}/reminder/complete")
    public ResponseEntity<Task> completeReminder(
            @PathVariable String id,
            @RequestBody Map<String, Object> payload
    ) {
        String actionNotes = (String) payload.get("actionNotes");
        String performedBy = (String) payload.getOrDefault("performedBy", "Staff");
        String performedByRole = (String) payload.getOrDefault("performedByRole", "STAFF");
        return ResponseEntity.ok(taskService.completeReminder(id, actionNotes, performedBy, performedByRole));
    }

    @PutMapping("/{id}/reminder/reschedule")
    public ResponseEntity<Task> rescheduleReminder(
            @PathVariable String id,
            @RequestBody Map<String, Object> payload
    ) {
        String newReminderDateTime = (String) payload.get("newReminderDateTime");
        String rescheduleReason = (String) payload.get("rescheduleReason");
        String performedBy = (String) payload.getOrDefault("performedBy", "Staff");
        String performedByRole = (String) payload.getOrDefault("performedByRole", "STAFF");

        Task.UserRef reminderAssignedTo = extractUserRefFromPayload(payload, "reminderAssignedTo");

        return ResponseEntity.ok(taskService.rescheduleReminder(id, newReminderDateTime, rescheduleReason, reminderAssignedTo, performedBy, performedByRole));
    }

    @GetMapping("/reminders/due")
    public ResponseEntity<List<Task>> getDueReminders(@RequestParam(required = false) String staffId) {
        String activeTenant = TenantContext.resolveTenantId(httpServletRequest);
        List<Task> due = taskService.getDueReminders(staffId).stream()
                .filter(t -> TenantContext.matchesTenant(t.getTenantId(), activeTenant))
                .collect(Collectors.toList());
        return ResponseEntity.ok(due);
    }

    @SuppressWarnings("unchecked")
    private Task.UserRef extractUserRefFromPayload(Map<String, Object> payload, String key) {
        if (payload.containsKey(key) && payload.get(key) instanceof Map) {
            Map<String, Object> map = (Map<String, Object>) payload.get(key);
            return Task.UserRef.builder()
                    .id((String) map.get("id"))
                    .name((String) map.get("name"))
                    .email((String) map.get("email"))
                    .role((String) map.get("role"))
                    .avatar((String) map.get("avatar"))
                    .build();
        } else if (payload.containsKey(key + "Id") || payload.containsKey(key + "Name")) {
            return Task.UserRef.builder()
                    .id((String) payload.get(key + "Id"))
                    .name((String) payload.get(key + "Name"))
                    .role("STAFF")
                    .build();
        }
        return null;
    }
}
