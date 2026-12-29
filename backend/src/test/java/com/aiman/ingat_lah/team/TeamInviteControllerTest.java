package com.aiman.ingat_lah.team;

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
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(TeamInviteController.class)
@Import(WebMvcSecurityTestConfig.class)
class TeamInviteControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtTokenProvider tokenProvider;

    @MockitoBean
    private TeamInviteService inviteService;

    private final UUID userId = UUID.randomUUID();
    private final UUID teamId = UUID.randomUUID();
    private Cookie accessToken;

    @BeforeEach
    void setUp() {
        accessToken = WebMvcSecurityTestConfig.accessTokenCookie(tokenProvider, userId);
    }

    @Test
    void join_withoutAToken_returns401() throws Exception {
        mockMvc.perform(post("/api/teams/join").with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"token\": \"x\"}"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(inviteService);
    }

    @Test
    void create_returns201WithTheTokenAndExpiry() throws Exception {
        when(inviteService.create(teamId, userId)).thenReturn(new InviteResponse("raw-token", Instant.parse("2026-12-22T08:00:00Z")));

        mockMvc.perform(post("/api/teams/{id}/invite", teamId).cookie(accessToken).with(csrf()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.token").value("raw-token"))
                .andExpect(jsonPath("$.data.expiresAt").value("2026-12-22T08:00:00Z"));
    }

    @Test
    void create_asANonLeader_returns403() throws Exception {
        when(inviteService.create(teamId, userId)).thenThrow(new ForbiddenException("Only the team leader can do this"));

        mockMvc.perform(post("/api/teams/{id}/invite", teamId).cookie(accessToken).with(csrf()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.result").value(false));
    }

    @Test
    void revoke_callsTheService() throws Exception {
        mockMvc.perform(delete("/api/teams/{id}/invite", teamId).cookie(accessToken).with(csrf()))
                .andExpect(status().isOk());

        verify(inviteService).revoke(teamId, userId);
    }

    @Test
    void join_returnsTheTeam() throws Exception {
        when(inviteService.join("raw-token", userId))
                .thenReturn(new TeamResponse(teamId, "Kancil", null, TeamRole.MEMBER, Instant.parse("2026-12-15T08:00:00Z")));

        mockMvc.perform(post("/api/teams/join").cookie(accessToken).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"token\": \"raw-token\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(teamId.toString()))
                .andExpect(jsonPath("$.data.role").value("MEMBER"));
    }

    @Test
    void join_withABadToken_returns404WithoutEchoingIt() throws Exception {
        when(inviteService.join("bad-token", userId)).thenThrow(new ResourceNotFoundException("Invite not found"));

        mockMvc.perform(post("/api/teams/join").cookie(accessToken).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"token\": \"bad-token\"}"))
                .andExpect(status().isNotFound())
                .andExpect(content().string(not(containsString("bad-token"))));
    }

    @Test
    void join_withABlankToken_returns400() throws Exception {
        mockMvc.perform(post("/api/teams/join").cookie(accessToken).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"token\": \" \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data.token").exists());
        verifyNoInteractions(inviteService);
    }
}
