package com.aiman.ingat_lah.user;

import com.aiman.ingat_lah.auth.RegisterRequest;
import org.mapstruct.Mapper;

@Mapper
public interface UserMapper {

    UserResponse toResponse(User user);

    /** Only email and full name: the password is hashed by the service and stored in {@code UserCredential}. */
    User toEntity(RegisterRequest request);
}
