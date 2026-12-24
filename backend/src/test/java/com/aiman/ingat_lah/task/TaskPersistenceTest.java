package com.aiman.ingat_lah.task;

import com.aiman.ingat_lah.TestcontainersConfiguration;
import com.aiman.ingat_lah.user.User;
import com.aiman.ingat_lah.user.UserRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.StaleStateException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Instant;
import java.util.UUID;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Runs against a real PostgreSQL. Two persistence contexts stand in for two browser tabs (or two requests).
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class TaskPersistenceTest {

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void anEditSavedFromAStaleCopy_doesNotUndeleteTheTask() {
        UUID taskId = createTask();

        EntityManager tabA = entityManagerFactory.createEntityManager();
        tabA.getTransaction().begin();
        Task staleCopy = tabA.find(Task.class, taskId);   // loaded while the task is still live

        inTransaction(tabB -> tabB.find(Task.class, taskId).markDeleted(Instant.now()));   // the other tab deletes it

        staleCopy.setTitle("edited in the first tab");
        assertThatThrownBy(() -> tabA.getTransaction().commit())   // ...then the first tab saves its edit
                .hasRootCauseInstanceOf(StaleStateException.class);
        tabA.close();

        assertThat(deletedAt(taskId)).as("the delete must survive the later edit").isNotNull();
    }

    @Test
    void twoEditsFromTheSameVersion_secondOneFailsAndTheFirstSurvives() {
        UUID taskId = createTask();

        EntityManager tabA = entityManagerFactory.createEntityManager();
        tabA.getTransaction().begin();
        Task copyA = tabA.find(Task.class, taskId);
        copyA.setTitle("second edit");

        inTransaction(tabB -> tabB.find(Task.class, taskId).setTitle("first edit"));

        assertThatThrownBy(() -> tabA.getTransaction().commit())
                .hasRootCauseInstanceOf(StaleStateException.class);
        tabA.close();

        assertThat(jdbc.queryForObject("select title from tasks where id = ?", String.class, taskId))
                .isEqualTo("first edit");
    }

    @Test
    void anAccidentalRepositoryDelete_stillSoftDeletesAVersionedTask() {
        UUID taskId = createTask();

        inTransaction(em -> em.remove(em.find(Task.class, taskId)));

        assertThat(deletedAt(taskId)).as("the row is kept and marked deleted").isNotNull();
    }

    @Test
    void anAccidentalRepositoryDelete_alsoMovesUpdatedAt_toTheSameInstantAsDeletedAt() {
        UUID taskId = createTask();
        Instant before = updatedAt(taskId);

        inTransaction(em -> em.remove(em.find(Task.class, taskId)));

        assertThat(updatedAt(taskId)).as("a delete is a change").isAfter(before);
        assertThat(updatedAt(taskId)).isEqualTo(deletedAtInstant(taskId));
    }

    @Test
    void everyChangeAddsOneToTheVersion() {
        UUID taskId = createTask();
        assertThat(version(taskId)).isZero();

        inTransaction(em -> em.find(Task.class, taskId).setTitle("edited"));
        inTransaction(em -> em.find(Task.class, taskId).changeStatus(TaskStatus.DONE, Instant.now()));

        assertThat(version(taskId)).isEqualTo(2);
    }

    @Test
    void softDelete_hidesTheTaskFromQueries_butKeepsTheRow() {
        UUID taskId = createTask();

        inTransaction(em -> em.find(Task.class, taskId).markDeleted(Instant.now()));

        EntityManager em = entityManagerFactory.createEntityManager();
        try {
            assertThat(em.find(Task.class, taskId)).isNull();
        } finally {
            em.close();
        }
        assertThat(deletedAt(taskId)).isNotNull();
    }

    private UUID createTask() {
        User owner = new User();
        owner.setEmail(UUID.randomUUID() + "@example.com");
        owner.setFullName("Owner");
        User saved = userRepository.save(owner);

        UUID[] id = new UUID[1];
        inTransaction(em -> {
            Task task = new Task();
            task.setTitle("A task");
            task.setOwner(em.getReference(User.class, saved.getId()));
            task.setAssignee(em.getReference(User.class, saved.getId()));
            em.persist(task);
            id[0] = task.getId();
        });
        return id[0];
    }

    private void inTransaction(Consumer<EntityManager> work) {
        EntityManager em = entityManagerFactory.createEntityManager();
        try {
            em.getTransaction().begin();
            work.accept(em);
            em.getTransaction().commit();
        } finally {
            em.close();
        }
    }

    private long version(UUID taskId) {
        return jdbc.queryForObject("select version from tasks where id = ?", Long.class, taskId);
    }

    private Instant updatedAt(UUID taskId) {
        return jdbc.queryForObject("select updated_at from tasks where id = ?", java.sql.Timestamp.class, taskId).toInstant();
    }

    private Instant deletedAtInstant(UUID taskId) {
        return jdbc.queryForObject("select deleted_at from tasks where id = ?", java.sql.Timestamp.class, taskId).toInstant();
    }

    private Object deletedAt(UUID taskId) {
        return jdbc.queryForObject("select deleted_at from tasks where id = ?", Object.class, taskId);
    }
}
