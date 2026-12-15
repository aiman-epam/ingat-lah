package com.aiman.ingat_lah.task;

import com.aiman.ingat_lah.user.User;
import com.aiman.ingat_lah.user.UserSummary;
import org.mapstruct.BeanMapping;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingTarget;
import org.mapstruct.NullValuePropertyMappingStrategy;

/**
 * Only plain fields are mapped. Owner, assignee, status and completion are set by the service and entity,
 * where the rules live.
 */
@Mapper
public interface TaskMapper {

    TaskResponse toResponse(Task task);

    UserSummary toSummary(User user);

    TimelineEntry toEntry(TaskHistory row);

    /** IGNORE nulls so an omitted priority keeps the entity default (MEDIUM). */
    @BeanMapping(nullValuePropertyMappingStrategy = NullValuePropertyMappingStrategy.IGNORE)
    @Mapping(target = "owner", ignore = true)
    @Mapping(target = "assignee", ignore = true)
    void applyCreate(CreateTaskRequest request, @MappingTarget Task task);

    /** Nulls are copied: PUT replaces the fields, so a missing description or due date clears it. */
    @Mapping(target = "owner", ignore = true)
    @Mapping(target = "assignee", ignore = true)
    @Mapping(target = "teamId", ignore = true)
    void applyUpdate(UpdateTaskRequest request, @MappingTarget Task task);
}
