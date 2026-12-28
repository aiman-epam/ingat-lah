package com.aiman.ingat_lah.user;

import com.aiman.ingat_lah.auth.RegisterRequest;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper
public interface UserMapper {

    UserResponse toResponse(User user);

    /** Only email and full name: the password is hashed by the service and stored in {@code UserCredential}. */
    @Mapping(target = "emailVerifiedAt", ignore = true)
    User toEntity(RegisterRequest request);
}
