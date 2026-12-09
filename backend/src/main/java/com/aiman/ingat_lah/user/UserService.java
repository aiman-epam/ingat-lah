package com.aiman.ingat_lah.user;

import java.util.UUID;

public interface UserService {

    UserResponse getById(UUID id);
}
