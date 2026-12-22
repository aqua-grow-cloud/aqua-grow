export interface FishSeed {
    id?: string;
    pondId?: string;
    date: string;
    fishTypeId: string;
    quantity: number;
    sizeInches?: number;
    sizeGrams?: number;
    description?: string;
    batchId?: string;
    status?: string;
}

export interface Batch {
    id?: string;
    pondId: string;
    name?: string;
    stockingDate: string;
    estimatedHarvestDate?: string;
    status: 'Active' | 'Harvested' | 'Completed' | 'Cancelled';
    fishSeeds?: FishSeed[];
    tenantId?: string;
}

export interface MonitoringLog {
    id?: string;
    batchId: string;
    date: string;
    doLevel?: number;
    ph?: number;
    temperature?: number;
    ammonia?: number;
    salinity?: number;
    turbidity?: number;
    tenantId?: string;
}

export interface SampleLog {
    id?: string;
    batchId: string;
    fishTypeId?: string;
    date: string;
    sampleCount?: number;
    totalSampleWeight?: number;
    averageWeight?: number;
    averageLength?: number;
    survivalEstimate?: number;
    tenantId?: string;
}
export enum FishStockEventType {
    SEED = 'SEED',
    HARVEST = 'HARVEST',
    MORTALITY = 'MORTALITY',
    SAMPLING = 'SAMPLING',
    TRANSFER_OUT = 'TRANSFER_OUT',
    TRANSFER_IN = 'TRANSFER_IN'
}

export interface FishStockEvent {
    id?: string;
    pondId: string;
    batchId: string;
    date: string;
    type: FishStockEventType;
    fishTypeId?: string;
    quantityDelta: number;
    avgWeightGram?: number;
    referenceId?: string;
    tenantId?: string;
}
