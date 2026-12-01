package org.example.eshop.commerce.integration;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class CommerceRuntimeTest {
    @Test void onlyExplicitlyNamedIsolatedDatabasesAllowMutationTests(){
        DatabaseInfoRepository database=mock(DatabaseInfoRepository.class);
        CommerceRuntimeService service=new CommerceRuntimeService(database);
        when(database.currentDatabaseName()).thenReturn("furniture_shop");
        assertFalse(service.runtime().isolatedData());
        when(database.currentDatabaseName()).thenReturn("furniture_shop_dev");
        assertTrue(service.runtime().isolatedData());
        when(database.currentDatabaseName()).thenReturn("furniture_shop_test_example");
        assertTrue(service.runtime().isolatedData());
        when(database.currentDatabaseName()).thenReturn("furniture_shop_test_",(String)null);
        assertFalse(service.runtime().isolatedData());assertFalse(service.runtime().isolatedData());
    }
}
