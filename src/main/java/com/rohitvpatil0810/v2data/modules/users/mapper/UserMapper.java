package com.rohitvpatil0810.v2data.modules.users.mapper;

import com.rohitvpatil0810.v2data.modules.auth.dto.RegistrationRequest;
import com.rohitvpatil0810.v2data.modules.users.entity.User;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper(componentModel = "spring")
public interface UserMapper {

    // id/createdAt are database-generated; isEmailVerified defaults to false
    // on persist; hashedPassword stays null until set after email verification.
    @Mapping(target = "id", ignore = true)
    @Mapping(target = "hashedPassword", ignore = true)
    @Mapping(target = "isEmailVerified", ignore = true)
    @Mapping(target = "createdAt", ignore = true)
    User toUserFromRegistrationRequest(RegistrationRequest registrationRequest);
}
