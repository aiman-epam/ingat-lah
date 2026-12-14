package com.aiman.ingat_lah.health;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class HealthServiceImplTest {

    @Mock
    private DataSource dataSource;

    @Mock
    private Connection connection;

    private HealthServiceImpl healthService;

    @BeforeEach
    void setUp() {
        healthService = new HealthServiceImpl(dataSource);
    }

    @Test
    void aValidConnection_meansUp_andTheConnectionIsGivenBack() throws SQLException {
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.isValid(anyInt())).thenReturn(true);

        HealthResponse health = healthService.check();

        assertThat(health).isEqualTo(new HealthResponse("UP", "UP"));
        verify(connection).close();
    }

    @Test
    void aConnectionThatIsNotValid_meansDown() throws SQLException {
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.isValid(anyInt())).thenReturn(false);

        assertThat(healthService.check()).isEqualTo(new HealthResponse("DOWN", "DOWN"));
        verify(connection).close();
    }

    @Test
    void noConnectionAtAll_meansDown_notAnException() throws SQLException {
        when(dataSource.getConnection()).thenThrow(new SQLException("connection refused"));

        assertThat(healthService.check()).isEqualTo(new HealthResponse("DOWN", "DOWN"));
    }
}
