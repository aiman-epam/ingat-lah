package com.aiman.ingat_lah.user;

import com.aiman.ingat_lah.auth.RegisterRequest;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper
public interface UserMapper {

    UserResponse toResponse(User user);

    /** The password is hashed by the service, never mapped. */
    @Mapping(target = "passwordHash", ignore = true)
    User toEntity(RegisterRequest request);
}
