package com.aiman.ingat_lah.task;

import com.aiman.ingat_lah.common.exception.BadRequestException;
import org.springframework.data.domain.Sort;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Which fields a client may sort the task list by. Everything else is rejected with a 400, so a request can never
 * sort by (or probe for) an internal column or a property that does not exist.
 * <p>
 * The public name is what the client sends. {@code priority} and {@code status} sort by their rank, not by the stored
 * text, so "priority descending" means HIGH first.
 */
final class TaskSortPolicy {

    private static final Map<String, String> SORTABLE = Map.of(
            "createdAt", "createdAt",
            "dueDate", "dueDate",
            "completedAt", "completedAt",
            "title", "title",
            "priority", "priorityRank",
            "status", "statusRank");

    /** Nullable columns: tasks without a value always come last, in both directions. */
    private static final Set<String> NULLS_LAST = Set.of("dueDate", "completedAt");

    private static final Sort DEFAULT_SORT = Sort.by(Sort.Direction.DESC, "createdAt");

    /** The history is a list of finished tasks, so it defaults to the one finished last. */
    private static final Sort HISTORY_DEFAULT_SORT = Sort.by(Sort.Direction.DESC, "completedAt");

    private TaskSortPolicy() {
    }

    /** The public names a client may sort by, in alphabetical order. The API docs list them. */
    static Set<String> sortableFields() {
        return new TreeSet<>(SORTABLE.keySet());
    }

    /**
     * Validates the requested sort and returns the sort to run. An empty sort means newest first.
     * The task id is always added last: without a tie-breaker, tasks with equal values (the same priority, say) can
     * come back in a different order for each page request, so a task shows up on two pages or on none.
     *
     * @throws BadRequestException if a field is not sortable
     */
    static Sort toEntitySort(Sort requested) {
        return toEntitySort(requested, DEFAULT_SORT);
    }

    /** Same rules as {@link #toEntitySort(Sort)}, but an empty sort means the most recently finished task first. */
    static Sort toHistoryEntitySort(Sort requested) {
        return toEntitySort(requested, HISTORY_DEFAULT_SORT);
    }

    private static Sort toEntitySort(Sort requested, Sort defaultSort) {
        Sort source = requested.isSorted() ? requested : defaultSort;

        List<Sort.Order> orders = new ArrayList<>();
        for (Sort.Order order : source) {
            String property = SORTABLE.get(order.getProperty());
            if (property == null) {
                throw new BadRequestException("Cannot sort by '%s'. Allowed: %s"
                        .formatted(order.getProperty(), new TreeSet<>(SORTABLE.keySet())));
            }
            Sort.Order mapped = new Sort.Order(order.getDirection(), property);
            if (order.isIgnoreCase()) {
                mapped = mapped.ignoreCase();
            }
            orders.add(NULLS_LAST.contains(order.getProperty()) ? mapped.nullsLast() : mapped);
        }
        orders.add(Sort.Order.asc("id"));
        return Sort.by(orders);
    }
}
