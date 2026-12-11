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

        assertThat(titles(page)).containsExactlyInAnyOrder("mine 1", "mine 2");
        assertThat(page.totalElements()).isEqualTo(2);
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
                .containsExactlyInAnyOrder("todo high", "done high");
        assertThat(titles(search(TaskStatus.TODO, TaskPriority.HIGH, PageRequest.of(0, 20))))
                .containsExactly("todo high");
        assertThat(search(TaskStatus.DONE, TaskPriority.LOW, PageRequest.of(0, 20)).content()).isEmpty();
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
        task(me, "done", TaskStatus.DONE, TaskPriority.LOW, null);
        task(me, "todo", TaskStatus.TODO, TaskPriority.LOW, null);
        task(me, "progress", TaskStatus.IN_PROGRESS, TaskPriority.LOW, null);

        assertThat(titles(search(null, null, sorted("status", Sort.Direction.ASC)))).containsExactly("todo", "progress", "done");
        assertThat(titles(search(null, null, sorted("status", Sort.Direction.DESC)))).containsExactly("done", "progress", "todo");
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

    private PageResponse<TaskResponse> search(TaskStatus status, TaskPriority priority, Pageable pageable) {
        return taskService.search(status, priority, pageable, me.getId());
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
        user.setPasswordHash("not-a-real-hash");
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

    private void createdAt(Task task, Instant instant) {
        jdbc.update("update tasks set created_at = ? where id = ?", java.sql.Timestamp.from(instant), task.getId());
    }
}
