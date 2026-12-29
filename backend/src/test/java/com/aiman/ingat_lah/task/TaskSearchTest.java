package com.aiman.ingat_lah.task;

import com.aiman.ingat_lah.TestcontainersConfiguration;
import com.aiman.ingat_lah.common.PageResponse;
import com.aiman.ingat_lah.common.exception.BadRequestException;
import com.aiman.ingat_lah.user.User;
import com.aiman.ingat_lah.user.UserRepository;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The task list on a real PostgreSQL, through the service: filters, ownership, paging, sorting and the query count.
 * Every test creates its own users, so tests do not see each other's tasks.
 */
@SpringBootTest(properties = "spring.jpa.properties.hibernate.generate_statistics=true")
@Import(TestcontainersConfiguration.class)
class TaskSearchTest {

    @Autowired
    private TaskService taskService;

    @Autowired
    private TaskRepository taskRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    private User me;
    private User someoneElse;

    @BeforeEach
    void createUsers() {
        me = user("Me");
        someoneElse = user("Someone else");
    }

    @Test
    void noFilters_returnsOnlyMyLiveTasks() {
        task(me, "mine 1", TaskStatus.TODO, TaskPriority.LOW, null);
        task(me, "mine 2", TaskStatus.DONE, TaskPriority.HIGH, null);
        Task deleted = task(me, "mine, deleted", TaskStatus.TODO, TaskPriority.LOW, null);
        deleted.markDeleted(Instant.now());
        taskRepository.saveAndFlush(deleted);
        task(someoneElse, "theirs", TaskStatus.TODO, TaskPriority.LOW, null);

        PageResponse<TaskResponse> page = search(null, null, PageRequest.of(0, 20));

        assertThat(titles(page)).as("a done task is in the history, not here").containsExactly("mine 1");
        assertThat(page.totalElements()).isEqualTo(1);
    }

    @Test
    void filterByStatus_priority_andBoth() {
        task(me, "todo low", TaskStatus.TODO, TaskPriority.LOW, null);
        task(me, "todo high", TaskStatus.TODO, TaskPriority.HIGH, null);
        task(me, "done high", TaskStatus.DONE, TaskPriority.HIGH, null);
        task(me, "progress low", TaskStatus.IN_PROGRESS, TaskPriority.LOW, null);

        assertThat(titles(search(TaskStatus.TODO, null, PageRequest.of(0, 20))))
                .containsExactlyInAnyOrder("todo low", "todo high");
        assertThat(titles(search(null, TaskPriority.HIGH, PageRequest.of(0, 20))))
                .containsExactly("todo high");
        assertThat(titles(search(TaskStatus.TODO, TaskPriority.HIGH, PageRequest.of(0, 20))))
                .containsExactly("todo high");
        assertThat(search(TaskStatus.DONE, TaskPriority.LOW, PageRequest.of(0, 20)).content()).isEmpty();
        assertThat(search(TaskStatus.DONE, null, PageRequest.of(0, 20)).content())
                .as("DONE gives an empty page, not a 400").isEmpty();
    }

    @Test
    void filters_neverReachAnotherUsersTasks() {
        task(someoneElse, "theirs", TaskStatus.TODO, TaskPriority.HIGH, null);

        assertThat(search(TaskStatus.TODO, TaskPriority.HIGH, PageRequest.of(0, 20)).content()).isEmpty();
    }

    @Test
    void pagination_returnsTheRightPagesAndTotals() {
        for (int i = 0; i < 25; i++) {
            task(me, "task %02d".formatted(i), TaskStatus.TODO, TaskPriority.MEDIUM, null);
        }

        PageResponse<TaskResponse> first = search(null, null, PageRequest.of(0, 10));
        PageResponse<TaskResponse> last = search(null, null, PageRequest.of(2, 10));
        PageResponse<TaskResponse> beyond = search(null, null, PageRequest.of(5, 10));

        assertThat(first.content()).hasSize(10);
        assertThat(first.page()).isZero();
        assertThat(first.size()).isEqualTo(10);
        assertThat(first.totalElements()).isEqualTo(25);
        assertThat(first.totalPages()).isEqualTo(3);
        assertThat(last.content()).hasSize(5);
        assertThat(beyond.content()).isEmpty();
        assertThat(beyond.totalElements()).as("totals are still right past the last page").isEqualTo(25);
    }

    @Test
    void totals_countOnlyTheTasksThatMatchTheFilters() {
        for (int i = 0; i < 7; i++) {
            task(me, "high %d".formatted(i), TaskStatus.TODO, TaskPriority.HIGH, null);
        }
        for (int i = 0; i < 4; i++) {
            task(me, "low %d".formatted(i), TaskStatus.TODO, TaskPriority.LOW, null);
        }

        PageResponse<TaskResponse> page = search(null, TaskPriority.HIGH, PageRequest.of(0, 5));

        assertThat(page.totalElements()).isEqualTo(7);
        assertThat(page.totalPages()).isEqualTo(2);
    }

    @Test
    void defaultSort_isNewestFirst() {
        Instant base = Instant.parse("2026-01-01T10:00:00Z");
        Task oldest = task(me, "oldest", TaskStatus.TODO, TaskPriority.LOW, null);
        Task middle = task(me, "middle", TaskStatus.TODO, TaskPriority.LOW, null);
        Task newest = task(me, "newest", TaskStatus.TODO, TaskPriority.LOW, null);
        createdAt(oldest, base);
        createdAt(middle, base.plus(1, ChronoUnit.HOURS));
        createdAt(newest, base.plus(2, ChronoUnit.HOURS));

        assertThat(titles(search(null, null, PageRequest.of(0, 20)))).containsExactly("newest", "middle", "oldest");
    }

    @Test
    void sortByPriority_usesTheNaturalOrder_notAlphabetical() {
        task(me, "medium", TaskStatus.TODO, TaskPriority.MEDIUM, null);
        task(me, "high", TaskStatus.TODO, TaskPriority.HIGH, null);
        task(me, "low", TaskStatus.TODO, TaskPriority.LOW, null);

        assertThat(titles(search(null, null, sorted("priority", Sort.Direction.ASC)))).containsExactly("low", "medium", "high");
        assertThat(titles(search(null, null, sorted("priority", Sort.Direction.DESC)))).containsExactly("high", "medium", "low");
    }

    @Test
    void sortByStatus_usesTheWorkflowOrder() {
        task(me, "todo", TaskStatus.TODO, TaskPriority.LOW, null);
        task(me, "progress", TaskStatus.IN_PROGRESS, TaskPriority.LOW, null);

        assertThat(titles(search(null, null, sorted("status", Sort.Direction.ASC)))).containsExactly("todo", "progress");
        assertThat(titles(search(null, null, sorted("status", Sort.Direction.DESC)))).containsExactly("progress", "todo");
    }

    @Test
    void sortByDueDate_putsTasksWithoutADueDateLast_inBothDirections() {
        task(me, "no date", TaskStatus.TODO, TaskPriority.LOW, null);
        task(me, "later", TaskStatus.TODO, TaskPriority.LOW, LocalDate.of(2026, 12, 31));
        task(me, "sooner", TaskStatus.TODO, TaskPriority.LOW, LocalDate.of(2026, 12, 1));

        assertThat(titles(search(null, null, sorted("dueDate", Sort.Direction.ASC)))).containsExactly("sooner", "later", "no date");
        assertThat(titles(search(null, null, sorted("dueDate", Sort.Direction.DESC)))).containsExactly("later", "sooner", "no date");
    }

    @Test
    void sortByTitle() {
        task(me, "banana", TaskStatus.TODO, TaskPriority.LOW, null);
        task(me, "apple", TaskStatus.TODO, TaskPriority.LOW, null);
        task(me, "cherry", TaskStatus.TODO, TaskPriority.LOW, null);

        assertThat(titles(search(null, null, sorted("title", Sort.Direction.ASC)))).containsExactly("apple", "banana", "cherry");
        assertThat(titles(search(null, null, sorted("title", Sort.Direction.DESC)))).containsExactly("cherry", "banana", "apple");
    }

    @Test
    void pages_areStable_whenManyTasksShareTheSortValue() {
        for (int i = 0; i < 30; i++) {
            task(me, "same priority %02d".formatted(i), TaskStatus.TODO, TaskPriority.MEDIUM, null);
        }

        Set<UUID> seen = new HashSet<>();
        List<UUID> all = new ArrayList<>();
        for (int page = 0; page < 3; page++) {
            for (TaskResponse task : search(null, null, PageRequest.of(page, 10, Sort.by("priority"))).content()) {
                seen.add(task.id());
                all.add(task.id());
            }
        }

        assertThat(all).as("30 results over 3 pages").hasSize(30);
        assertThat(seen).as("no task twice, none missing").hasSize(30);
    }

    @Test
    void aPageNumberThatOverflowsTheOffset_isABadRequest_notAServerError() {
        assertThatThrownBy(() -> search(null, null, PageRequest.of(50_000_000, 100)))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("Page number is too large");
    }

    @Test
    void sortByTitle_canIgnoreCase() {
        task(me, "banana", TaskStatus.TODO, TaskPriority.LOW, null);
        task(me, "Cherry", TaskStatus.TODO, TaskPriority.LOW, null);
        task(me, "apple", TaskStatus.TODO, TaskPriority.LOW, null);

        Pageable ignoringCase = PageRequest.of(0, 20, Sort.by(Sort.Order.asc("title").ignoreCase()));

        assertThat(titles(search(null, null, ignoringCase))).containsExactly("apple", "banana", "Cherry");
    }

    @Test
    void aSortFieldThatIsNotWhitelisted_isABadRequest() {
        assertThatThrownBy(() -> search(null, null, PageRequest.of(0, 20, Sort.by("owner"))))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void aPageOfTasks_costsTwoQueries_notTwoPerTask() {
        for (int i = 0; i < 12; i++) {
            task(me, "task %d".formatted(i), TaskStatus.TODO, TaskPriority.MEDIUM, null);
        }
        Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        statistics.clear();

        PageResponse<TaskResponse> page = search(null, null, PageRequest.of(0, 10));

        assertThat(page.content()).hasSize(10);
        assertThat(page.content().getFirst().owner().fullName()).isEqualTo("Me");
        assertThat(statistics.getPrepareStatementCount())
                .as("one query for the page, one for the total: owner and assignee come with the page")
                .isEqualTo(2);
    }

    @Test
    void history_listsOnlyMyFinishedTasks() {
        task(me, "done 1", TaskStatus.DONE, TaskPriority.LOW, null);
        task(me, "done 2", TaskStatus.DONE, TaskPriority.HIGH, null);
        task(me, "todo", TaskStatus.TODO, TaskPriority.LOW, null);
        task(me, "in progress", TaskStatus.IN_PROGRESS, TaskPriority.LOW, null);
        task(someoneElse, "theirs, done", TaskStatus.DONE, TaskPriority.LOW, null);
        Task deleted = task(me, "mine, done, deleted", TaskStatus.DONE, TaskPriority.LOW, null);
        deleted.markDeleted(Instant.now());
        taskRepository.saveAndFlush(deleted);

        PageResponse<TaskResponse> page = history(PageRequest.of(0, 20));

        assertThat(titles(page)).containsExactlyInAnyOrder("done 1", "done 2");
        assertThat(page.totalElements()).isEqualTo(2);
    }

    @Test
    void history_defaultIsTheLastFinishedFirst_notTheLastCreated() {
        Instant base = Instant.parse("2026-01-01T10:00:00Z");
        Task createdFirst = task(me, "finished second", TaskStatus.DONE, TaskPriority.LOW, null);
        Task createdSecond = task(me, "finished last", TaskStatus.DONE, TaskPriority.LOW, null);
        Task createdThird = task(me, "finished first", TaskStatus.DONE, TaskPriority.LOW, null);
        completedAt(createdFirst, base.plus(1, ChronoUnit.HOURS));
        completedAt(createdSecond, base.plus(2, ChronoUnit.HOURS));
        completedAt(createdThird, base);

        assertThat(titles(history(PageRequest.of(0, 20))))
                .containsExactly("finished last", "finished second", "finished first");
    }

    @Test
    void history_canBeSortedByAnAllowedField_andNotByAnyOther() {
        task(me, "banana", TaskStatus.DONE, TaskPriority.LOW, null);
        task(me, "apple", TaskStatus.DONE, TaskPriority.LOW, null);

        assertThat(titles(history(sorted("title", Sort.Direction.ASC)))).containsExactly("apple", "banana");
        assertThat(titles(history(sorted("title", Sort.Direction.DESC)))).containsExactly("banana", "apple");
        assertThatThrownBy(() -> history(PageRequest.of(0, 20, Sort.by("owner"))))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void completingATask_addsItToTheHistory_andCompletingItAgainChangesNothing() {
        Task open = task(me, "to finish", TaskStatus.TODO, TaskPriority.LOW, null);
        assertThat(history(PageRequest.of(0, 20)).content()).isEmpty();

        taskService.complete(open.getId(), me.getId());
        PageResponse<TaskResponse> afterFirst = history(PageRequest.of(0, 20));
        taskService.complete(open.getId(), me.getId());
        PageResponse<TaskResponse> afterSecond = history(PageRequest.of(0, 20));

        assertThat(titles(afterFirst)).containsExactly("to finish");
        assertThat(afterFirst.content().getFirst().completedAt()).isNotNull();
        assertThat(afterSecond.content()).hasSize(1);
        assertThat(afterSecond.content().getFirst().completedAt())
                .as("completing again must not move the completion time")
                .isEqualTo(afterFirst.content().getFirst().completedAt());
    }

    @Test
    void updatingATaskToDone_addsItToTheHistory_andMovingItBackTakesItOut() {
        Task open = task(me, "reopened", TaskStatus.TODO, TaskPriority.LOW, null);

        TaskResponse done = taskService.update(open.getId(),
                new UpdateTaskRequest(0L, "reopened", null, TaskStatus.DONE, TaskPriority.LOW, null), me.getId());
        assertThat(titles(history(PageRequest.of(0, 20)))).containsExactly("reopened");

        taskService.update(open.getId(), new UpdateTaskRequest(done.version(), "reopened", null, TaskStatus.IN_PROGRESS, TaskPriority.LOW, null), me.getId());
        assertThat(history(PageRequest.of(0, 20)).content()).isEmpty();
    }

    @Test
    void aFinishedTaskThatIsDeleted_isNoLongerInTheHistory() {
        Task done = task(me, "finished, then deleted", TaskStatus.DONE, TaskPriority.LOW, null);
        task(me, "finished, kept", TaskStatus.DONE, TaskPriority.LOW, null);

        taskService.delete(done.getId(), me.getId());

        assertThat(titles(history(PageRequest.of(0, 20)))).containsExactly("finished, kept");
    }

    @Test
    void history_pagination_returnsTheRightPagesAndTotals() {
        for (int i = 0; i < 25; i++) {
            task(me, "done %02d".formatted(i), TaskStatus.DONE, TaskPriority.MEDIUM, null);
        }
        task(me, "not finished", TaskStatus.TODO, TaskPriority.MEDIUM, null);

        PageResponse<TaskResponse> first = history(PageRequest.of(0, 10));
        PageResponse<TaskResponse> last = history(PageRequest.of(2, 10));

        assertThat(first.content()).hasSize(10);
        assertThat(first.totalElements()).as("the unfinished task is not counted").isEqualTo(25);
        assertThat(first.totalPages()).isEqualTo(3);
        assertThat(last.content()).hasSize(5);
        assertThat(history(PageRequest.of(5, 10)).content()).isEmpty();
    }

    @Test
    void history_pages_areStable_whenManyTasksFinishedAtTheSameMoment() {
        Instant sameMoment = Instant.parse("2026-01-01T10:00:00Z");
        for (int i = 0; i < 12; i++) {
            completedAt(task(me, "task %02d".formatted(i), TaskStatus.DONE, TaskPriority.LOW, null), sameMoment);
        }

        Set<UUID> seen = new HashSet<>();
        for (int page = 0; page < 3; page++) {
            history(PageRequest.of(page, 5)).content().forEach(task -> seen.add(task.id()));
        }

        assertThat(seen).as("every task appears once across the pages").hasSize(12);
    }

    @Test
    void aPageOfHistory_costsTwoQueries_notTwoPerTask() {
        for (int i = 0; i < 12; i++) {
            task(me, "done %d".formatted(i), TaskStatus.DONE, TaskPriority.MEDIUM, null);
        }
        Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        statistics.clear();

        PageResponse<TaskResponse> page = history(PageRequest.of(0, 10));

        assertThat(page.content()).hasSize(10);
        assertThat(statistics.getPrepareStatementCount()).isEqualTo(2);
    }

    private PageResponse<TaskResponse> history(Pageable pageable) {
        return taskService.history(HistoryScope.ALL, pageable, me.getId());
    }

    private PageResponse<TaskResponse> search(TaskStatus status, TaskPriority priority, Pageable pageable) {
        return taskService.search(status, priority, null, pageable, me.getId());
    }

    private static Pageable sorted(String field, Sort.Direction direction) {
        return PageRequest.of(0, 20, Sort.by(direction, field));
    }

    private static List<String> titles(PageResponse<TaskResponse> page) {
        return page.content().stream().map(TaskResponse::title).toList();
    }

    private User user(String name) {
        User user = new User();
        user.setEmail(UUID.randomUUID() + "@example.com");
        user.setFullName(name);
        return userRepository.save(user);
    }

    private Task task(User owner, String title, TaskStatus status, TaskPriority priority, LocalDate dueDate) {
        Task task = new Task();
        task.setTitle(title);
        task.setOwner(owner);
        task.setAssignee(owner);
        task.setPriority(priority);
        task.setDueDate(dueDate);
        task.changeStatus(status, Instant.now());
        return taskRepository.saveAndFlush(task);
    }

    private void completedAt(Task task, Instant instant) {
        jdbc.update("update tasks set completed_at = ? where id = ?", java.sql.Timestamp.from(instant), task.getId());
    }

    private void createdAt(Task task, Instant instant) {
        jdbc.update("update tasks set created_at = ? where id = ?", java.sql.Timestamp.from(instant), task.getId());
    }
}
