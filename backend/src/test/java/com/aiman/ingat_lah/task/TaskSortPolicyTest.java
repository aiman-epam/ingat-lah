package com.aiman.ingat_lah.task;

import com.aiman.ingat_lah.common.exception.BadRequestException;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Sort;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TaskSortPolicyTest {

    @Test
    void noSortRequested_meansNewestFirst_withTheIdAsTieBreaker() {
        Sort sort = TaskSortPolicy.toEntitySort(Sort.unsorted());

        assertThat(sort).containsExactly(Sort.Order.desc("createdAt"), Sort.Order.asc("id"));
    }

    @Test
    void history_withNoSortRequested_meansTheLastFinishedFirst_withTheIdAsTieBreaker() {
        Sort sort = TaskSortPolicy.toHistoryEntitySort(Sort.unsorted());

        assertThat(sort).containsExactly(Sort.Order.desc("completedAt").nullsLast(), Sort.Order.asc("id"));
    }

    @Test
    void history_usesTheSameWhitelist_asTheList() {
        Sort sort = TaskSortPolicy.toHistoryEntitySort(Sort.by(Sort.Order.asc("title")));

        assertThat(sort).containsExactly(Sort.Order.asc("title"), Sort.Order.asc("id"));
        assertThatThrownBy(() -> TaskSortPolicy.toHistoryEntitySort(Sort.by("owner")))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void anAllowedField_isKept_inTheRequestedDirection_andTheIdIsAlwaysLast() {
        Sort sort = TaskSortPolicy.toEntitySort(Sort.by(Sort.Order.asc("title"), Sort.Order.desc("createdAt")));

        assertThat(sort).containsExactly(
                Sort.Order.asc("title"), Sort.Order.desc("createdAt"), Sort.Order.asc("id"));
    }

    @Test
    void ignoreCase_isKept_whenTheClientAsksForIt() {
        Sort sort = TaskSortPolicy.toEntitySort(Sort.by(Sort.Order.asc("title").ignoreCase()));

        assertThat(sort.getOrderFor("title").isIgnoreCase()).isTrue();
    }

    @Test
    void priorityAndStatus_sortByRank_notByTheStoredText() {
        Sort sort = TaskSortPolicy.toEntitySort(Sort.by(Sort.Order.desc("priority"), Sort.Order.asc("status")));

        assertThat(sort).containsExactly(
                Sort.Order.desc("priorityRank"), Sort.Order.asc("statusRank"), Sort.Order.asc("id"));
    }

    @Test
    void nullableFields_putTasksWithoutAValueLast_inBothDirections() {
        Sort ascending = TaskSortPolicy.toEntitySort(Sort.by(Sort.Order.asc("dueDate")));
        Sort descending = TaskSortPolicy.toEntitySort(Sort.by(Sort.Order.desc("completedAt")));

        assertThat(ascending.getOrderFor("dueDate").getNullHandling()).isEqualTo(Sort.NullHandling.NULLS_LAST);
        assertThat(descending.getOrderFor("completedAt").getNullHandling()).isEqualTo(Sort.NullHandling.NULLS_LAST);
    }

    @Test
    void aFieldThatIsNotWhitelisted_isABadRequest_andNamesTheAllowedOnes() {
        assertThatThrownBy(() -> TaskSortPolicy.toEntitySort(Sort.by("password")))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("Cannot sort by 'password'")
                .hasMessageContaining("createdAt")
                .hasMessageContaining("priority");
    }

    @Test
    void internalNames_cannotBeSmuggledIn() {
        // the rank columns and the owner are real properties, but they are not part of the public sort names
        for (String internal : new String[]{"priorityRank", "statusRank", "owner", "owner.passwordHash", "id", "deletedAt"}) {
            assertThatThrownBy(() -> TaskSortPolicy.toEntitySort(Sort.by(internal)))
                    .as("sorting by '%s'", internal)
                    .isInstanceOf(BadRequestException.class);
        }
    }
}
