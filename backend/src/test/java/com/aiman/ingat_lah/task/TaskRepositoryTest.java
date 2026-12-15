package com.aiman.ingat_lah.task;

import com.aiman.ingat_lah.TestcontainersConfiguration;
import com.aiman.ingat_lah.user.User;
import com.aiman.ingat_lah.user.UserRepository;
import jakarta.persistence.EntityManager;
import org.hibernate.Hibernate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@code visibleTo} with {@code hasId} is the query behind every single-task read and write, so it decides who can touch a task.
 * Runs on a real PostgreSQL. Each test rolls back, so tests do not see each other's rows.
 */
@DataJpaTest
@Import(TestcontainersConfiguration.class)
class TaskRepositoryTest {

    @Autowired
    private TaskRepository taskRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private EntityManager entityManager;

    private User owner;
    private User someoneElse;

    @BeforeEach
    void createUsers() {
        owner = user("Owner");
        someoneElse = user("Someone else");
    }

    @Test
    void theOwner_findsTheTask_withOwnerAndAssigneeAlreadyLoaded() {
        Task task = taskOf(owner, someoneElse);
        taskRepository.flush();
        entityManager.clear();

        Task found = find(task.getId(), owner.getId()).orElseThrow();

        assertThat(found.getId()).isEqualTo(task.getId());
        assertThat(Hibernate.isInitialized(found.getOwner())).isTrue();
        assertThat(Hibernate.isInitialized(found.getAssignee())).isTrue();
    }

    @Test
    void someoneElse_findsNothing_evenWithTheRightTaskId() {
        Task task = taskOf(owner);
        taskRepository.flush();
        entityManager.clear();

        assertThat(find(task.getId(), someoneElse.getId())).isEmpty();
    }

    @Test
    void aSoftDeletedTask_isNotFound_evenForItsOwner() {
        Task task = taskOf(owner);
        task.markDeleted(Instant.now());
        taskRepository.flush();
        entityManager.clear();

        assertThat(find(task.getId(), owner.getId())).isEmpty();
    }

    @Test
    void anUnknownId_findsNothing() {
        assertThat(find(UUID.randomUUID(), owner.getId())).isEmpty();
    }

    private java.util.Optional<Task> find(UUID taskId, UUID userId) {
        return taskRepository.findOne(TaskSpecifications.visibleTo(userId).and(TaskSpecifications.hasId(taskId)));
    }

    private User user(String name) {
        User user = new User();
        user.setEmail(UUID.randomUUID() + "@example.com");
        user.setFullName(name);
        return userRepository.saveAndFlush(user);
    }

    private Task taskOf(User taskOwner) {
        return taskOf(taskOwner, taskOwner);
    }

    /** A different assignee, so the owner and the assignee are two separate rows that the query has to load. */
    private Task taskOf(User taskOwner, User taskAssignee) {
        Task task = new Task();
        task.setTitle("A task");
        task.setOwner(taskOwner);
        task.setAssignee(taskAssignee);
        return taskRepository.saveAndFlush(task);
    }
}
