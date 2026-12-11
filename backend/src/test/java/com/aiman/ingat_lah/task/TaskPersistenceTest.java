package com.aiman.ingat_lah.task;

import com.aiman.ingat_lah.TestcontainersConfiguration;
import com.aiman.ingat_lah.user.User;
import com.aiman.ingat_lah.user.UserRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Instant;
import java.util.UUID;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;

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
        tabA.getTransaction().commit();                   // ...then the first tab saves its edit
        tabA.close();

        assertThat(deletedAt(taskId)).as("the delete must survive the later edit").isNotNull();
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
        owner.setPasswordHash("not-a-real-hash");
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

    private Object deletedAt(UUID taskId) {
        return jdbc.queryForObject("select deleted_at from tasks where id = ?", Object.class, taskId);
    }
}
