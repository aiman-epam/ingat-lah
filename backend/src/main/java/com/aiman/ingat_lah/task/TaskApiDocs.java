package com.aiman.ingat_lah.task;

import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.parameters.Parameter;
import org.springdoc.core.customizers.OperationCustomizer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;

/**
 * Tells Swagger which fields {@code sort} accepts. The list comes from {@link TaskSortPolicy}, the one place that
 * decides it, so the documentation cannot drift from what the API really allows.
 */
@Component
class TaskApiDocs implements OperationCustomizer {

    private final int maxPageSize;

    TaskApiDocs(@Value("${spring.data.web.pageable.max-page-size}") int maxPageSize) {
        this.maxPageSize = maxPageSize;
    }

    @Override
    public Operation customize(Operation operation, HandlerMethod handlerMethod) {
        if (handlerMethod.getBeanType() != TaskController.class || operation.getParameters() == null) {
            return operation;
        }
        for (Parameter parameter : operation.getParameters()) {
            if ("size".equals(parameter.getName())) {
                parameter.setDescription("How many tasks per page. A larger value is capped to " + maxPageSize + ".");
            }
            if ("sort".equals(parameter.getName())) {
                parameter.setDescription("`field,asc` or `field,desc`. Repeat the parameter to sort by more fields. "
                        + "Allowed fields: " + String.join(", ", TaskSortPolicy.sortableFields()) + ". Any other field is a 400.");
            }
        }
        return operation;
    }
}
