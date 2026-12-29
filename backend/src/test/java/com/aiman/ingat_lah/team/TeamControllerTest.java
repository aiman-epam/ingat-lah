package com.aiman.ingat_lah.team;

import com.aiman.ingat_lah.common.PageResponse;
import com.aiman.ingat_lah.common.exception.ForbiddenException;
import com.aiman.ingat_lah.common.exception.ResourceNotFoundException;
import com.aiman.ingat_lah.security.JwtTokenProvider;
import com.aiman.ingat_lah.security.WebMvcSecurityTestConfig;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(TeamController.class)
@Import(WebMvcSecurityTestConfig.class)
class TeamControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtTokenProvider tokenProvider;

    @MockitoBean
    private TeamService teamService;

    private final UUID userId = UUID.randomUUID();
    private final UUID teamId = UUID.randomUUID();
    private Cookie accessToken;

    @BeforeEach
    void setUp() {
        accessToken = WebMvcSecurityTestConfig.accessTokenCookie(tokenProvider, userId);
    }

    @Test
    void withoutAToken_returns401() throws Exception {
        mockMvc.perform(get("/api/teams"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.result").value(false));
        verifyNoInteractions(teamService);
    }

    @Test
    void create_returns201WithTheTeam() throws Exception {
        when(teamService.create(any(CreateTeamRequest.class), eq(userId)))
                .thenReturn(new TeamResponse(teamId, "Kancil", null, TeamRole.LEADER, Instant.parse("2026-12-15T08:00:00Z")));

        mockMvc.perform(post("/api/teams").cookie(accessToken).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name": "Kancil"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.result").value(true))
                .andExpect(jsonPath("$.data.id").value(teamId.toString()))
                .andExpect(jsonPath("$.data.role").value("LEADER"));
    }

    @Test
    void create_withABlankName_returns400WithTheFieldError() throws Exception {
        mockMvc.perform(post("/api/teams").cookie(accessToken).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name": "  "}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data.name").exists());
        verifyNoInteractions(teamService);
    }

    @Test
    void listMine_returnsAPage() throws Exception {
        when(teamService.listMine(any(), eq(userId)))
                .thenReturn(new PageResponse<>(List.of(new TeamResponse(teamId, "Kancil", null, TeamRole.MEMBER, Instant.now())), 0, 20, 1, 1));

        mockMvc.perform(get("/api/teams").cookie(accessToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].name").value("Kancil"))
                .andExpect(jsonPath("$.data.totalElements").value(1));
    }

    @Test
    void get_ofATeamThatIsNotYours_returns404() throws Exception {
        when(teamService.get(teamId, userId)).thenThrow(new ResourceNotFoundException("Team not found"));

        mockMvc.perform(get("/api/teams/{id}", teamId).cookie(accessToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.result").value(false));
    }

    @Test
    void removeMember_asANonLeader_returns403InTheResponseShape() throws Exception {
        UUID target = UUID.randomUUID();
        doThrow(new ForbiddenException("Only the team leader can do this"))
                .when(teamService).removeMember(teamId, target, userId);

        mockMvc.perform(delete("/api/teams/{id}/members/{userId}", teamId, target).cookie(accessToken).with(csrf()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.result").value(false))
                .andExpect(jsonPath("$.msg").value("Only the team leader can do this"));
    }

    @Test
    void updateDescription_passesTheTextAndTheLoggedInUser() throws Exception {
        when(teamService.updateDescription(eq(teamId), any(UpdateTeamRequest.class), eq(userId)))
                .thenReturn(new TeamResponse(teamId, "Kancil", "Hello", TeamRole.LEADER, Instant.parse("2026-12-15T08:00:00Z")));

        mockMvc.perform(patch("/api/teams/{id}", teamId).cookie(accessToken).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"description\": \"Hello\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.description").value("Hello"));

        verify(teamService).updateDescription(eq(teamId), eq(new UpdateTeamRequest("Hello")), eq(userId));
    }

    @Test
    void updateDescription_over500Characters_returns400() throws Exception {
        mockMvc.perform(patch("/api/teams/{id}", teamId).cookie(accessToken).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"description\": \"" + "x".repeat(501) + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data.description").exists());
        verifyNoInteractions(teamService);
    }

    @Test
    void leave_usesTheLoggedInUser_notAPathValue() throws Exception {
        mockMvc.perform(delete("/api/teams/{id}/members/me", teamId).cookie(accessToken).with(csrf()))
                .andExpect(status().isOk());

        verify(teamService).leave(teamId, userId);
    }

    @Test
    void handOver_passesTheNewLeader() throws Exception {
        UUID next = UUID.randomUUID();

        mockMvc.perform(put("/api/teams/{id}/leader", teamId).cookie(accessToken).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\": \"" + next + "\"}"))
                .andExpect(status().isOk());

        verify(teamService).handOverLeadership(teamId, next, userId);
    }

    @Test
    void handOver_withoutAUserId_returns400() throws Exception {
        mockMvc.perform(put("/api/teams/{id}/leader", teamId).cookie(accessToken).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data.userId").exists());
        verifyNoInteractions(teamService);
    }

    @Test
    void delete_callsTheService() throws Exception {
        mockMvc.perform(delete("/api/teams/{id}", teamId).cookie(accessToken).with(csrf()))
                .andExpect(status().isOk());

        verify(teamService).delete(teamId, userId);
    }
}
