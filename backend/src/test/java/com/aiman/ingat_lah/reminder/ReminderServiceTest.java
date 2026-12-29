package com.aiman.ingat_lah.reminder;

import com.aiman.ingat_lah.TestcontainersConfiguration;
import com.aiman.ingat_lah.task.Task;
import com.aiman.ingat_lah.task.TaskPriority;
import com.aiman.ingat_lah.task.TaskRepository;
import com.aiman.ingat_lah.task.TaskStatus;
import com.aiman.ingat_lah.team.CreateTeamRequest;
import com.aiman.ingat_lah.team.TeamService;
import com.aiman.ingat_lah.user.User;
import com.aiman.ingat_lah.user.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The reminder job on a real PostgreSQL, with real commits (the claim is one UPDATE, so a rolled-back test
 * transaction would hide what it does). Mail and AI are mocks: no test sends mail or calls the AI. The clock is fixed.
 * The rows are removed after each test.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class ReminderServiceTest {

    /** 2026-12-29 10:00 in Malaysia (UTC+8) is 02:00 UTC. */
    private static final Instant TEN_AM = Instant.parse("2026-12-29T02:00:00Z");
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 29);

    @Autowired
    private TaskRepository taskRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private TeamService teamService;

    @Autowired
    private JdbcTemplate jdbc;

    private final EmailSender emailSender = mock(EmailSender.class);
    private final AnthropicReminderWriter aiWriter = mock(AnthropicReminderWriter.class);
    private User assignee;
    private UUID teamId;

    @BeforeEach
    void setUp() {
        assignee = user("Aiman");
        when(aiWriter.write(any())).thenReturn(new ReminderMessage("AI subject", "AI body"));
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("delete from tasks where owner_id in (select id from users where email like '%@reminder.test')");
        jdbc.update("delete from team_members where user_id in (select id from users where email like '%@reminder.test')");
        if (teamId != null) {
            jdbc.update("delete from tasks where team_id = ?", teamId);
            jdbc.update("delete from teams where id = ?", teamId);
        }
        jdbc.update("delete from users where email like '%@reminder.test'");
    }

    @Test
    void aTaskDueToday_getsOneEmailAtTenAm_withTheAiText() {
        task(TODAY, TaskStatus.TODO, assignee);

        int sent = service(TEN_AM, 100).sendDueReminders();

        assertThat(sent).isEqualTo(1);
        ArgumentCaptor<String> text = ArgumentCaptor.forClass(String.class);
        verify(emailSender).send(eq(assignee.getEmail()), eq("AI subject"), text.capture(), any());
        assertThat(text.getValue()).startsWith("Hi Aiman,").contains("AI body");
    }

    @Test
    void justBeforeTenAm_nothingIsSent() {
        task(TODAY, TaskStatus.TODO, assignee);

        int sent = service(TEN_AM.minusSeconds(1), 100).sendDueReminders();

        assertThat(sent).isZero();
        verify(emailSender, never()).send(anyString(), anyString(), anyString(), any());
    }

    @Test
    void theLastMinuteOfTheMalaysiaDay_stillCountsAsToday_andTheNextDayDoesNot() {
        // 15:59 UTC on the 29th is 23:59 in Malaysia, still the 29th. A task due the 30th is not due yet.
        task(TODAY, TaskStatus.TODO, assignee);
        task(LocalDate.of(2026, 12, 30), TaskStatus.TODO, assignee);

        assertThat(service(Instant.parse("2026-12-29T15:59:00Z"), 100).sendDueReminders()).isEqualTo(1);
    }

    @Test
    void aTaskDueYesterday_orTomorrow_orDone_orWithoutAssignee_isNotReminded() {
        task(TODAY.minusDays(1), TaskStatus.TODO, assignee);
        task(TODAY.plusDays(1), TaskStatus.TODO, assignee);
        task(TODAY, TaskStatus.DONE, assignee);
        task(TODAY, TaskStatus.TODO, null);

        assertThat(service(TEN_AM, 100).sendDueReminders()).isZero();
        verify(emailSender, never()).send(anyString(), anyString(), anyString(), any());
    }

    @Test
    void aSecondRun_doesNotSendTheSameReminderAgain() {
        task(TODAY, TaskStatus.TODO, assignee);
        ReminderService service = service(TEN_AM, 100);

        assertThat(service.sendDueReminders()).isEqualTo(1);
        assertThat(service.sendDueReminders()).isZero();
        verify(emailSender, times(1)).send(anyString(), anyString(), anyString(), any());
    }

    @Test
    void twoClaimsOfOneTask_giveOneWinner() {
        Task task = task(TODAY, TaskStatus.TODO, assignee);

        int first = taskRepository.claimReminder(task.getId(), assignee.getId(), TODAY, TEN_AM);
        int second = taskRepository.claimReminder(task.getId(), assignee.getId(), TODAY, TEN_AM);

        assertThat(first).isEqualTo(1);
        assertThat(second).isZero();
    }

    @Test
    void aTaskFinishedAfterItWasListed_isNotClaimed() {
        Task task = task(TODAY, TaskStatus.TODO, assignee);
        jdbc.update("update tasks set status = 'DONE' where id = ?", task.getId());

        assertThat(taskRepository.claimReminder(task.getId(), assignee.getId(), TODAY, TEN_AM)).isZero();
    }

    @Test
    void aTaskReassignedAfterItWasListed_isNotClaimed_soTheOldAssigneeGetsNoMail() {
        Task task = task(TODAY, TaskStatus.TODO, assignee);
        User other = user("Other");
        jdbc.update("update tasks set assignee_id = ? where id = ?", other.getId(), task.getId());

        assertThat(taskRepository.claimReminder(task.getId(), assignee.getId(), TODAY, TEN_AM)).isZero();
        assertThat(taskRepository.claimReminder(task.getId(), other.getId(), TODAY, TEN_AM)).isEqualTo(1);
    }

    @Test
    void aTaskWhoseMailKeepsFailing_isGivenUpAfterThreeTries_andDoesNotFillTheBatch() {
        task(TODAY, TaskStatus.TODO, assignee);
        doThrow(new IllegalStateException("bad address")).when(emailSender).send(anyString(), anyString(), anyString(), any());
        ReminderService service = service(TEN_AM, 100);

        service.sendDueReminders();
        service.sendDueReminders();
        service.sendDueReminders();
        service.sendDueReminders();

        verify(emailSender, times(3)).send(anyString(), anyString(), anyString(), any());
    }

    @Test
    void aReleaseThatFails_doesNotStopTheRestOfTheRun() {
        // The mail fails, and the release throws too: the second task must still be reminded.
        TaskRepository repo = mock(TaskRepository.class, org.mockito.AdditionalAnswers.delegatesTo(taskRepository));
        task(TODAY, TaskStatus.TODO, assignee);
        task(TODAY, TaskStatus.TODO, assignee);
        doThrow(new IllegalStateException("SMTP down")).doNothing().when(emailSender).send(anyString(), anyString(), anyString(), any());
        doThrow(new IllegalStateException("database down")).when(repo).releaseReminder(any(), any());
        ReminderProperties properties = new ReminderProperties(true, LocalTime.of(10, 0), 100, Duration.ofSeconds(10),
                "claude-haiku-5-5", "test");

        int sent = new ReminderService(repo, emailSender, aiWriter, new TemplateReminderWriter(), new ReminderEmailRenderer(new com.aiman.ingat_lah.mail.MailTemplates()), properties,
                Clock.fixed(TEN_AM, ZoneOffset.UTC)).sendDueReminders();

        assertThat(sent).isEqualTo(1);
    }

    @Test
    void aLineBreakInTheTitle_neverReachesTheSubject_whenTheTemplateIsUsed() {
        Task task = task(TODAY, TaskStatus.TODO, assignee);
        jdbc.update("update tasks set title = ? where id = ?", "Pay\r\nBcc: x", task.getId());
        when(aiWriter.write(any())).thenThrow(new IllegalStateException("AI down"));

        service(TEN_AM, 100).sendDueReminders();

        ArgumentCaptor<String> subject = ArgumentCaptor.forClass(String.class);
        verify(emailSender).send(anyString(), subject.capture(), anyString(), any());
        assertThat(subject.getValue()).doesNotContain("\r").doesNotContain("\n");
    }

    @Test
    void whenTheAiFails_theTemplateIsSent() {
        task(TODAY, TaskStatus.TODO, assignee);
        when(aiWriter.write(any())).thenThrow(new IllegalStateException("AI down"));

        int sent = service(TEN_AM, 100).sendDueReminders();

        assertThat(sent).isEqualTo(1);
        ArgumentCaptor<String> subject = ArgumentCaptor.forClass(String.class);
        verify(emailSender).send(eq(assignee.getEmail()), subject.capture(), anyString(), any());
        assertThat(subject.getValue()).isEqualTo("Reminder: \"A task\" is due today");
    }

    @Test
    void whenTheMailFails_theClaimIsGivenBack_andTheNextRunSendsIt() {
        task(TODAY, TaskStatus.TODO, assignee);
        ReminderService service = service(TEN_AM, 100);
        doThrow(new IllegalStateException("SMTP down")).doNothing().when(emailSender).send(anyString(), anyString(), anyString(), any());

        assertThat(service.sendDueReminders()).isZero();
        assertThat(service.sendDueReminders()).isEqualTo(1);
    }

    @Test
    void oneFailedMail_doesNotStopTheRestOfTheRun() {
        task(TODAY, TaskStatus.TODO, assignee);
        task(TODAY, TaskStatus.TODO, assignee);
        doThrow(new IllegalStateException("SMTP down")).doNothing().when(emailSender).send(anyString(), anyString(), anyString(), any());

        assertThat(service(TEN_AM, 100).sendDueReminders()).isEqualTo(1);
    }

    @Test
    void aRunSendsAtMostBatchSizeReminders() {
        task(TODAY, TaskStatus.TODO, assignee);
        task(TODAY, TaskStatus.TODO, assignee);
        task(TODAY, TaskStatus.TODO, assignee);
        ReminderService service = service(TEN_AM, 2);

        assertThat(service.sendDueReminders()).isEqualTo(2);
        assertThat(service.sendDueReminders()).isEqualTo(1);
    }

    @Test
    void aNewDueDate_alsoResetsTheFailureCount() {
        Task task = task(TODAY, TaskStatus.TODO, assignee);
        jdbc.update("update tasks set reminder_failures = 3 where id = ?", task.getId());

        Task reloaded = taskRepository.findById(task.getId()).orElseThrow();
        reloaded.setDueDate(TODAY.plusDays(2));
        taskRepository.saveAndFlush(reloaded);

        assertThat(taskRepository.findById(task.getId()).orElseThrow().getReminderFailures()).isZero();
    }

    @Test
    void aNewDueDate_getsItsOwnReminder() {
        Task task = task(TODAY, TaskStatus.TODO, assignee);
        service(TEN_AM, 100).sendDueReminders();
        assertThat(taskRepository.findById(task.getId()).orElseThrow().getReminderSentAt()).isNotNull();

        Task reloaded = taskRepository.findById(task.getId()).orElseThrow();
        reloaded.setDueDate(TODAY.plusDays(1));
        taskRepository.saveAndFlush(reloaded);

        assertThat(taskRepository.findById(task.getId()).orElseThrow().getReminderSentAt()).isNull();
    }

    @Test
    void theSameDueDateSavedAgain_keepsTheReminderMark() {
        Task task = task(TODAY, TaskStatus.TODO, assignee);
        service(TEN_AM, 100).sendDueReminders();

        Task reloaded = taskRepository.findById(task.getId()).orElseThrow();
        reloaded.setDueDate(TODAY);
        reloaded.setTitle("Renamed");
        taskRepository.saveAndFlush(reloaded);

        assertThat(taskRepository.findById(task.getId()).orElseThrow().getReminderSentAt()).isNotNull();
    }

    @Test
    void aTeamTaskOfADeletedTeam_isNotReminded() {
        teamId = teamService.create(new CreateTeamRequest("Kancil", null), assignee.getId()).id();
        Task task = task(TODAY, TaskStatus.TODO, assignee);
        jdbc.update("update tasks set team_id = ? where id = ?", teamId, task.getId());
        jdbc.update("update teams set deleted_at = now() where id = ?", teamId);

        assertThat(service(TEN_AM, 100).sendDueReminders()).isZero();
    }

    private ReminderService service(Instant now, int batchSize) {
        ReminderProperties properties = new ReminderProperties(true, LocalTime.of(10, 0), batchSize, Duration.ofSeconds(10),
                "claude-haiku-5-5", "test");
        return new ReminderService(taskRepository, emailSender, aiWriter, new TemplateReminderWriter(), new ReminderEmailRenderer(new com.aiman.ingat_lah.mail.MailTemplates()), properties,
                Clock.fixed(now, ZoneOffset.UTC));
    }

    private User user(String name) {
        User user = new User();
        user.setEmail(UUID.randomUUID() + "@reminder.test");
        user.setFullName(name);
        return userRepository.saveAndFlush(user);
    }

    private Task task(LocalDate dueDate, TaskStatus status, User taskAssignee) {
        Task task = new Task();
        task.setTitle("A task");
        task.setPriority(TaskPriority.HIGH);
        task.setOwner(assignee);
        task.setAssignee(taskAssignee);
        task.setDueDate(dueDate);
        task.changeStatus(status, TEN_AM);
        return taskRepository.saveAndFlush(task);
    }
}
