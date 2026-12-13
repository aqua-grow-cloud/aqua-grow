package com.aquagrow.api.service;

import com.aquagrow.api.dto.AvailableFishStock;
import com.aquagrow.api.model.FishStockBalance;
import com.aquagrow.api.model.FishType;
import com.aquagrow.api.repository.FishStockBalanceRepository;
import com.aquagrow.api.repository.FishTypeRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class FishStockBalanceServiceTest {

    @Mock
    private FishStockBalanceRepository fishStockBalanceRepository;

    @Mock
    private FishTypeRepository fishTypeRepository;

    @InjectMocks
    private FishStockBalanceService fishStockBalanceService;

    @Test
    void adjustBalance_withPositiveDelta_addsOrCreatesInOneStatement() {
        fishStockBalanceService.adjustBalance("tenant-1", "pond-1", "type-1", 50);

        verify(fishStockBalanceRepository)
                .upsertBalance(anyString(), eq("tenant-1"), eq("pond-1"), eq("type-1"), eq(50));
        verify(fishStockBalanceRepository, never()).incrementBalance(anyString(), anyString(), anyString(), anyInt());
    }

    @Test
    void adjustBalance_withNegativeDelta_updatesTheExistingRowOnly() {
        when(fishStockBalanceRepository.incrementBalance("tenant-1", "pond-1", "type-1", -5)).thenReturn(1);

        fishStockBalanceService.adjustBalance("tenant-1", "pond-1", "type-1", -5);

        verify(fishStockBalanceRepository).incrementBalance("tenant-1", "pond-1", "type-1", -5);
        verify(fishStockBalanceRepository, never())
                .upsertBalance(anyString(), anyString(), anyString(), anyString(), anyInt());
    }

    @Test
    void adjustBalance_withZeroDelta_doesNothing() {
        fishStockBalanceService.adjustBalance("tenant-1", "pond-1", "type-1", 0);

        verify(fishStockBalanceRepository, never()).incrementBalance(anyString(), anyString(), anyString(), anyInt());
        verify(fishStockBalanceRepository, never())
                .upsertBalance(anyString(), anyString(), anyString(), anyString(), anyInt());
    }

    @Test
    void getAvailableStock_resolvesFishTypeNamesAndIncludesZeroBalances() {
        FishStockBalance withStock = FishStockBalance.builder()
                .pondId("pond-1").fishTypeId("type-1").tenantId("tenant-1").balance(80).build();
        FishStockBalance ranOut = FishStockBalance.builder()
                .pondId("pond-1").fishTypeId("type-2").tenantId("tenant-1").balance(0).build();
        when(fishStockBalanceRepository.findByTenantIdAndPondId("tenant-1", "pond-1"))
                .thenReturn(List.of(withStock, ranOut));
        when(fishTypeRepository.findByTenantId("tenant-1")).thenReturn(List.of(
                FishType.builder().id("type-1").name("Rohu").tenantId("tenant-1").build(),
                FishType.builder().id("type-2").name("Catla").tenantId("tenant-1").build()
        ));

        List<AvailableFishStock> result = fishStockBalanceService.getAvailableStock("tenant-1", "pond-1");

        assertThat(result).hasSize(2);
        assertThat(result).extracting(AvailableFishStock::fishTypeName)
                .containsExactlyInAnyOrder("Rohu", "Catla");
        assertThat(result).filteredOn(r -> r.fishTypeId().equals("type-2"))
                .first()
                .satisfies(r -> assertThat(r.availableCount()).isEqualTo(0));
    }
}
