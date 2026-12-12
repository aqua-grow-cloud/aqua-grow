package com.aquagrow.api.service;

import com.aquagrow.api.dto.AvailableFishStock;
import com.aquagrow.api.model.FishStockBalance;
import com.aquagrow.api.model.FishType;
import com.aquagrow.api.repository.FishStockBalanceRepository;
import com.aquagrow.api.repository.FishTypeRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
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
    void adjustBalance_whenRowExists_incrementsInPlace() {
        when(fishStockBalanceRepository.incrementBalance("tenant-1", "pond-1", "type-1", 50))
                .thenReturn(1);

        fishStockBalanceService.adjustBalance("tenant-1", "pond-1", "type-1", 50);

        verify(fishStockBalanceRepository).incrementBalance("tenant-1", "pond-1", "type-1", 50);
        verify(fishStockBalanceRepository, never()).save(any(FishStockBalance.class));
    }

    @Test
    void adjustBalance_whenNoRowExists_createsOneWithDeltaAsInitialBalance() {
        when(fishStockBalanceRepository.incrementBalance("tenant-1", "pond-1", "type-1", 50))
                .thenReturn(0);

        fishStockBalanceService.adjustBalance("tenant-1", "pond-1", "type-1", 50);

        ArgumentCaptor<FishStockBalance> captor = ArgumentCaptor.forClass(FishStockBalance.class);
        verify(fishStockBalanceRepository).save(captor.capture());
        assertThat(captor.getValue().getTenantId()).isEqualTo("tenant-1");
        assertThat(captor.getValue().getPondId()).isEqualTo("pond-1");
        assertThat(captor.getValue().getFishTypeId()).isEqualTo("type-1");
        assertThat(captor.getValue().getBalance()).isEqualTo(50);
    }

    @Test
    void adjustBalance_withZeroDelta_doesNothing() {
        fishStockBalanceService.adjustBalance("tenant-1", "pond-1", "type-1", 0);

        verify(fishStockBalanceRepository, never()).incrementBalance(anyString(), anyString(), anyString(), anyInt());
        verify(fishStockBalanceRepository, never()).save(any(FishStockBalance.class));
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
