package com.aiman.ingat_lah.team;

import java.util.UUID;

public interface TeamInviteService {

    InviteResponse create(UUID teamId, UUID userId);

    void revoke(UUID teamId, UUID userId);

    TeamResponse join(String token, UUID userId);
}
