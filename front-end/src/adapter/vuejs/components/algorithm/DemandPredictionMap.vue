<template>
  <div class="demand-prediction" data-testid="demand-prediction">
    <!-- Headline figures -->
    <div class="demand-prediction__tiles">
      <v-card variant="outlined" class="demand-prediction__tile">
        <span class="demand-prediction__tile-label">{{ t('infrastructurePlan.demandPrediction.appliedContainers') }}</span>
        <span class="demand-prediction__tile-value">
          {{ formatInteger(prediction.appliedContainers) }}
          <small>/ {{ formatInteger(prediction.containers.length) }}</small>
        </span>
      </v-card>
      <v-card variant="outlined" class="demand-prediction__tile">
        <span class="demand-prediction__tile-label">{{ t('infrastructurePlan.demandPrediction.coveredPopulation') }}</span>
        <span class="demand-prediction__tile-value">{{ formatInteger(prediction.coveredPopulation) }}</span>
      </v-card>
      <v-card variant="outlined" class="demand-prediction__tile">
        <span class="demand-prediction__tile-label">{{ t('infrastructurePlan.demandPrediction.executionDemand') }}</span>
        <span class="demand-prediction__tile-value">
          {{ formatDecimal(totalExecutionDemand) }}
          <small>{{ t('infrastructurePlan.demandPrediction.litersPerDay') }}</small>
        </span>
      </v-card>
      <v-card variant="outlined" class="demand-prediction__tile">
        <span class="demand-prediction__tile-label">{{ t('infrastructurePlan.demandPrediction.parameters') }}</span>
        <span class="demand-prediction__tile-value demand-prediction__tile-value--small">
          {{ t('infrastructurePlan.demandPrediction.parametersValue', {
            radius: formatInteger(prediction.radiusMeters),
            subdivisions: prediction.cellSubdivisions,
            rate: formatDecimal(prediction.litersPerInhabitantPerDay),
          }) }}
        </span>
      </v-card>
    </div>
    <p class="text-caption text-medium-emphasis mb-4">{{ t('infrastructurePlan.demandPrediction.note') }}</p>

    <!-- Filters: one row above the map -->
    <div class="demand-prediction__filters">
      <v-text-field
        v-model="nameFilter"
        :placeholder="t('infrastructurePlan.demandPrediction.filters.name')"
        prepend-inner-icon="mdi-magnify"
        variant="outlined"
        density="compact"
        hide-details
        clearable
        class="demand-prediction__filter"
        data-testid="demand-prediction-name-filter"
      />
      <v-select
        v-model="wasteTypeFilter"
        :items="wasteTypeItems"
        :label="t('infrastructurePlan.demandPrediction.filters.wasteTypes')"
        :placeholder="t('infrastructurePlan.demandPrediction.filters.all')"
        persistent-placeholder
        multiple
        chips
        closable-chips
        variant="outlined"
        density="compact"
        hide-details
        class="demand-prediction__filter"
        data-testid="demand-prediction-waste-type-filter"
      />
      <v-select
        v-model="statusFilter"
        :items="statusItems"
        :label="t('infrastructurePlan.demandPrediction.filters.statuses')"
        :placeholder="t('infrastructurePlan.demandPrediction.filters.all')"
        persistent-placeholder
        multiple
        chips
        closable-chips
        variant="outlined"
        density="compact"
        hide-details
        class="demand-prediction__filter"
        data-testid="demand-prediction-status-filter"
      />
      <v-btn
        v-if="filterActive"
        variant="text"
        prepend-icon="mdi-filter-remove-outline"
        data-testid="demand-prediction-clear-filters"
        @click="clearFilters"
      >
        {{ t('infrastructurePlan.demandPrediction.filters.clear') }}
      </v-btn>
    </div>
    <div class="demand-prediction__filters">
      <v-checkbox
        v-model="showRegions"
        :label="t('infrastructurePlan.demandPrediction.showRegions')"
        color="primary"
        density="compact"
        hide-details
      />
      <v-checkbox
        v-model="showCells"
        :label="t('infrastructurePlan.demandPrediction.showHeatmap')"
        color="primary"
        density="compact"
        hide-details
      />
      <v-spacer />
      <span class="text-caption text-medium-emphasis">
        {{ t('infrastructurePlan.demandPrediction.dataset', {
          name: prediction.datasetName,
          size: formatInteger(prediction.cellSizeMeters),
        }) }}
      </span>
    </div>

    <v-alert
      v-for="warning in warnings"
      :key="warning"
      type="warning"
      variant="tonal"
      density="compact"
      class="mb-3"
    >
      {{ warning }}
    </v-alert>

    <!-- Map -->
    <div ref="mapStage" class="demand-prediction__map-stage">
      <div
        ref="mapContainer"
        class="demand-prediction__map"
        role="img"
        :aria-label="t('infrastructurePlan.demandPrediction.mapLabel')"
      />
    </div>

    <!-- Legend -->
    <div class="demand-prediction__legend" data-testid="demand-prediction-legend">
      <div class="demand-prediction__legend-group">
        <span class="demand-prediction__legend-title">{{ t('infrastructurePlan.demandPrediction.legend.population') }}</span>
        <span
          v-for="populationClass in populationLegend"
          :key="populationClass.color"
          class="demand-prediction__legend-item"
        >
          <span class="demand-prediction__swatch" :style="{ background: populationClass.color }" />
          {{ formatInteger(populationClass.lower) }}–{{ formatInteger(populationClass.upper) }}
        </span>
        <span class="demand-prediction__legend-item">
          <span class="demand-prediction__swatch demand-prediction__swatch--faded" />
          {{ t('infrastructurePlan.demandPrediction.legend.outsideRadius') }}
        </span>
      </div>
      <div class="demand-prediction__legend-group">
        <span class="demand-prediction__legend-item">
          <span class="demand-prediction__line" />
          {{ t('infrastructurePlan.demandPrediction.legend.region', { radius: formatInteger(prediction.radiusMeters) }) }}
        </span>
        <span v-if="filterActive" class="demand-prediction__legend-item">
          <span class="demand-prediction__line demand-prediction__line--hidden" />
          {{ t('infrastructurePlan.demandPrediction.legend.filteredRegion') }}
        </span>
        <span class="demand-prediction__legend-item">
          <span class="demand-prediction__dot" />
          {{ t('infrastructurePlan.demandPrediction.legend.container') }}
        </span>
        <span class="demand-prediction__legend-item">
          <span class="demand-prediction__dot demand-prediction__dot--hollow" />
          {{ t('infrastructurePlan.demandPrediction.legend.outOfCoverage') }}
        </span>
        <span class="demand-prediction__legend-item">
          <span class="demand-prediction__line demand-prediction__line--selected" />
          {{ t('infrastructurePlan.demandPrediction.legend.selected') }}
        </span>
      </div>
    </div>

    <!-- Table view -->
    <p class="text-subtitle-1 font-weight-bold mt-6 mb-0">
      {{ t('infrastructurePlan.demandPrediction.table.title') }}
    </p>
    <p class="text-caption text-medium-emphasis mb-2" data-testid="demand-prediction-shown">
      {{ t('infrastructurePlan.demandPrediction.table.shown', {
        shown: formatInteger(visibleContainers.length),
        total: formatInteger(prediction.containers.length),
        demand: formatDecimal(visibleExecutionDemand),
      }) }}
    </p>
    <v-table density="compact" class="demand-prediction__table" data-testid="demand-prediction-table">
      <thead>
        <tr>
          <th>{{ t('infrastructurePlan.demandPrediction.table.container') }}</th>
          <th>{{ t('infrastructurePlan.demandPrediction.table.wasteType') }}</th>
          <th class="text-end">{{ t('infrastructurePlan.demandPrediction.table.capacity') }}</th>
          <th class="text-end">{{ t('infrastructurePlan.demandPrediction.table.share') }}</th>
          <th class="text-end">{{ t('infrastructurePlan.demandPrediction.table.population') }}</th>
          <th class="text-end">{{ t('infrastructurePlan.demandPrediction.table.previous') }}</th>
          <th class="text-end">{{ t('infrastructurePlan.demandPrediction.table.predicted') }}</th>
          <th>{{ t('infrastructurePlan.demandPrediction.table.status') }}</th>
        </tr>
      </thead>
      <tbody>
        <tr v-if="visibleContainers.length === 0">
          <td :colspan="TABLE_COLUMNS" class="text-center text-medium-emphasis">
            {{ t('infrastructurePlan.demandPrediction.table.empty') }}
          </td>
        </tr>
        <tr
          v-for="container in visibleContainers"
          :key="container.containerId"
          :class="{ 'demand-prediction__row--selected': container.siteIndex === selectedSiteIndex }"
          class="demand-prediction__row"
          @click="selectSite(container.siteIndex, true)"
        >
          <td>{{ container.name }}</td>
          <td>{{ wasteTypeText(container.wasteType) }}</td>
          <td class="text-end">{{ formatInteger(container.capacityLiters) }}</td>
          <td class="text-end">{{ formatPercent(container.capacityShare) }}</td>
          <td class="text-end">{{ container.outOfCoverage ? NO_VALUE : formatInteger(container.population) }}</td>
          <td class="text-end">{{ container.previousDemandLitersPerDay == null ? NO_VALUE : formatDecimal(container.previousDemandLitersPerDay) }}</td>
          <td class="text-end font-weight-bold">{{ container.outOfCoverage ? NO_VALUE : formatDecimal(container.predictedDemandLitersPerDay) }}</td>
          <td>
            <v-chip
              size="small"
              variant="tonal"
              :color="statusOf(container).color"
              :prepend-icon="statusOf(container).icon"
            >
              {{ statusOf(container).label }}
            </v-chip>
          </td>
        </tr>
      </tbody>
    </v-table>
  </div>
</template>

<script setup lang="ts">
import type { Circle, CircleMarker, LayerGroup, Map as LeafletMap, PathOptions, Polygon, Renderer } from 'leaflet';
import { computed, nextTick, onBeforeUnmount, onMounted, ref, shallowRef, watch } from 'vue';
import { useI18n } from 'vue-i18n';
import {
  DEMAND_CONTAINER_STATUSES,
  DemandContainerStatus,
  coveredPopulation,
  demandContainerStatus,
  escapeHtml,
  executionDemand,
  filterPredictionContainers,
  isDemandContainerFilterActive,
  populationClasses,
  populationColor,
  predictionWasteTypes,
  siteIndexesOf,
  type DemandContainerFilter,
  type PopulationClass,
} from '@/adapter/vuejs/utils/demand-prediction-map';
import { loadLeaflet, type LeafletApi } from '@/adapter/vuejs/utils/leaflet';
import { wasteTypeLabel } from '@/domain/enumerate/waste-type';
import type {
  DemandPredictionContainer,
  DemandPredictionCoordinate,
  DemandPredictionDetail,
  DemandPredictionSite,
} from '@/domain/read-model/demand-prediction';

const props = defineProps<{
  prediction: DemandPredictionDetail;
}>();

const { t, locale } = useI18n();

/** Chart ink and surface (data-visualization palette, light mode). */
const INK = '#191919';
const SURFACE = '#ffffff';
/** Highlight of the selected site: categorical slot 2 (orange), apart from the blue ramp. */
const SELECTED = '#f47230';
const CELL_FILL_OPACITY = 0.7;
const CELL_OUTSIDE_OPACITY = 0.3;
const TILE_OPACITY = 0.75;
const CELL_STROKE_WEIGHT = 0.5;
const CELL_STROKE_OPACITY = 0.35;
const REGION_WEIGHT = 2;
/** Regions of sites whose containers are all hidden by the filters stay faint, to keep the partition readable. */
const HIDDEN_REGION_WEIGHT = 1;
const HIDDEN_REGION_OPACITY = 0.25;
const SELECTED_WEIGHT = 3;
const SELECTED_FILL_OPACITY = 0.12;
const RADIUS_DASH = '6 6';
const MARKER_RADIUS = 6;
const MARKER_RING = 2;
const TILE_URL = 'https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png';
const TILE_ATTRIBUTION = '&copy; OpenStreetMap contributors';
const DEFAULT_CENTER: [number, number] = [28.2916, -16.6291];
const DEFAULT_ZOOM = 10;
/** Fractional zoom steps, so that fitting a city-sized set of containers does not leave half the island around it. */
const ZOOM_SNAP = 0.25;
const FIT_PADDING: [number, number] = [24, 24];
const CANVAS_PADDING = 0.5;
const NO_SITE = -1;
/** Shown instead of a number that does not apply (out of coverage, unknown previous demand). */
const NO_VALUE = '—';
const DECIMALS = 1;
const PERCENT_DECIMALS = 0;
const TABLE_COLUMNS = 8;
const EMPTY_TEXT = '';
const STATUS_STYLES: Readonly<Record<DemandContainerStatus, { color: string; icon: string }>> = Object.freeze({
  [DemandContainerStatus.APPLIED]: { color: 'success', icon: 'mdi-check' },
  [DemandContainerStatus.UNCHANGED]: { color: 'default', icon: 'mdi-minus' },
  [DemandContainerStatus.OUT_OF_COVERAGE]: { color: 'warning', icon: 'mdi-map-marker-off' },
});

const mapStage = ref<HTMLElement | null>(null);
const mapContainer = ref<HTMLElement | null>(null);
const leaflet = shallowRef<LeafletApi | null>(null);
const mapInstance = shallowRef<LeafletMap | null>(null);
const renderer = shallowRef<Renderer | null>(null);
const cellsLayer = shallowRef<LayerGroup | null>(null);
const regionsLayer = shallowRef<LayerGroup | null>(null);
const highlightLayer = shallowRef<LayerGroup | null>(null);
const markersLayer = shallowRef<LayerGroup | null>(null);
let resizeObserver: ResizeObserver | null = null;

const selectedSiteIndex = ref<number>(NO_SITE);
const showRegions = ref(true);
const showCells = ref(true);
const nameFilter = ref<string | null>(EMPTY_TEXT);
const wasteTypeFilter = ref<string[]>([]);
const statusFilter = ref<DemandContainerStatus[]>([]);

const wasteTypeItems = computed(() =>
  predictionWasteTypes(props.prediction).map((wasteType) => ({ title: wasteTypeLabel(t, wasteType), value: wasteType })),
);
const statusItems = computed(() =>
  DEMAND_CONTAINER_STATUSES.map((status) => ({ title: statusLabel(status), value: status })),
);
const filter = computed<DemandContainerFilter>(() => ({
  name: nameFilter.value ?? EMPTY_TEXT,
  wasteTypes: wasteTypeFilter.value,
  statuses: statusFilter.value,
}));
const filterActive = computed(() => isDemandContainerFilterActive(filter.value));
const containersById = computed(
  () => new Map(props.prediction.containers.map((container) => [container.containerId, container])),
);
/** Containers that pass the filters (all of them when no filter is set), highest predicted demand first. */
const visibleContainers = computed(() => filterPredictionContainers(props.prediction, filter.value));
const visibleSiteIndexes = computed(() => siteIndexesOf(visibleContainers.value));
/** Sites with some container on the population grid (out-of-coverage sites have no region). */
const coveredSites = computed(() =>
  props.prediction.sites.filter((site) =>
    site.containerIds.some((id) => containersById.value.get(id)?.outOfCoverage === false),
  ),
);
const sitesByIndex = computed(() => new Map(props.prediction.sites.map((site) => [site.index, site])));
const totalExecutionDemand = computed(() => executionDemand(props.prediction.containers));
const visibleExecutionDemand = computed(() => executionDemand(visibleContainers.value));
const populationLegend = computed<PopulationClass[]>(() =>
  populationClasses(props.prediction.cells.map((cell) => cell.population)),
);

const warnings = computed(() => {
  const result: string[] = [];
  const outside = props.prediction.containers.filter((container) => container.outOfCoverage).length;
  if (outside > 0) {
    result.push(t('infrastructurePlan.demandPrediction.warnings.outOfCoverage', { count: outside }));
  }
  const empty = props.prediction.containers.filter(
    (container) => !container.outOfCoverage && container.population <= 0,
  ).length;
  if (empty > 0) {
    result.push(t('infrastructurePlan.demandPrediction.warnings.noPopulation', {
      count: empty,
      radius: Math.round(props.prediction.radiusMeters),
    }));
  }
  return result;
});

/**
 * Fill opacity of a cell: the more of its population falls within the radius of some container,
 * the stronger (cells cut by the radius are only partly covered).
 */
function cellOpacity(population: number, covered: number): number {
  const fraction = population > 0 ? Math.min(covered / population, 1) : 0;
  return CELL_OUTSIDE_OPACITY + (CELL_FILL_OPACITY - CELL_OUTSIDE_OPACITY) * fraction;
}

function numberFormat(options: Intl.NumberFormatOptions): Intl.NumberFormat {
  return new Intl.NumberFormat(locale.value, options);
}

function formatInteger(value: number): string {
  return numberFormat({ maximumFractionDigits: 0 }).format(value);
}

function formatDecimal(value: number): string {
  return numberFormat({ minimumFractionDigits: DECIMALS, maximumFractionDigits: DECIMALS }).format(value);
}

function formatPercent(value: number): string {
  return numberFormat({ style: 'percent', maximumFractionDigits: PERCENT_DECIMALS }).format(value);
}

function statusLabel(status: DemandContainerStatus): string {
  return t(`infrastructurePlan.demandPrediction.status.${status}`);
}

function statusOf(container: DemandPredictionContainer): { label: string; color: string; icon: string } {
  const status = demandContainerStatus(container);
  return { label: statusLabel(status), ...STATUS_STYLES[status] };
}

function wasteTypeText(wasteType: string | null): string {
  return wasteType ? wasteTypeLabel(t, wasteType) : NO_VALUE;
}

function clearFilters(): void {
  nameFilter.value = EMPTY_TEXT;
  wasteTypeFilter.value = [];
  statusFilter.value = [];
}

function toLatLng(point: DemandPredictionCoordinate): [number, number] {
  return [point[1], point[0]];
}

function siteName(site: DemandPredictionSite): string {
  return site.containerIds
    .map((id) => containersById.value.get(id)?.name ?? id)
    .join(', ');
}

function siteTooltip(site: DemandPredictionSite): string {
  return `<strong>${escapeHtml(siteName(site))}</strong><br>`
    + `${escapeHtml(t('infrastructurePlan.demandPrediction.tooltip.population', { value: formatInteger(site.population) }))}<br>`
    + `${escapeHtml(t('infrastructurePlan.demandPrediction.tooltip.demand', { value: formatDecimal(site.dailyDemandLitersPerDay) }))}`;
}

function containerTooltip(container: DemandPredictionContainer): string {
  const previous = container.previousDemandLitersPerDay == null ? NO_VALUE : formatDecimal(container.previousDemandLitersPerDay);
  const lines = [
    `<strong>${escapeHtml(container.name)}</strong>`,
    escapeHtml(wasteTypeText(container.wasteType)),
    escapeHtml(t('infrastructurePlan.demandPrediction.tooltip.change', {
      previous,
      predicted: container.outOfCoverage ? previous : formatDecimal(container.predictedDemandLitersPerDay),
    })),
    escapeHtml(t('infrastructurePlan.demandPrediction.tooltip.share', { value: formatPercent(container.capacityShare) })),
  ];
  if (container.outOfCoverage) {
    lines.push(escapeHtml(t('infrastructurePlan.demandPrediction.status.outOfCoverage')));
  }
  return lines.join('<br>');
}

async function initializeMap(): Promise<void> {
  if (!mapContainer.value || mapInstance.value) {
    return;
  }
  const L = await loadLeaflet();
  leaflet.value = L;
  const map = L.map(mapContainer.value, { zoomSnap: ZOOM_SNAP }).setView(DEFAULT_CENTER, DEFAULT_ZOOM);
  L.tileLayer(TILE_URL, { attribution: TILE_ATTRIBUTION, opacity: TILE_OPACITY }).addTo(map);
  renderer.value = L.canvas({ padding: CANVAS_PADDING });
  cellsLayer.value = L.layerGroup().addTo(map);
  regionsLayer.value = L.layerGroup().addTo(map);
  highlightLayer.value = L.layerGroup().addTo(map);
  markersLayer.value = L.layerGroup().addTo(map);
  mapInstance.value = map;
  map.invalidateSize();
  render();
  fitToContainers(props.prediction.containers);
}

function render(): void {
  renderCells();
  renderRegions();
  renderHighlight();
  renderMarkers();
}

function renderCells(): void {
  const L = leaflet.value;
  const layer = cellsLayer.value;
  if (!L || !layer) {
    return;
  }
  layer.clearLayers();
  if (!showCells.value) {
    return;
  }
  const classes = populationLegend.value;
  for (const cell of props.prediction.cells) {
    const color = populationColor(cell.population, classes);
    if (!color) {
      continue;
    }
    const covered = coveredPopulation(cell);
    const owners = cell.assignments
      .map((assignment) => sitesByIndex.value.get(assignment.siteIndex))
      .filter((site): site is DemandPredictionSite => site !== undefined)
      .map((site) => siteName(site));
    const style: PathOptions = {
      renderer: renderer.value ?? undefined,
      color: INK,
      weight: CELL_STROKE_WEIGHT,
      opacity: CELL_STROKE_OPACITY,
      fillColor: color,
      fillOpacity: cellOpacity(cell.population, covered),
    };
    const polygon: Polygon = L.polygon(cell.rings.map((ring) => ring.map(toLatLng)), style);
    const assigned = owners.length > 0
      ? t('infrastructurePlan.demandPrediction.tooltip.assignedTo', { names: owners.join(', ') })
      : t('infrastructurePlan.demandPrediction.legend.outsideRadius');
    polygon.bindTooltip(
      `${escapeHtml(t('infrastructurePlan.demandPrediction.tooltip.cell', { value: formatInteger(cell.population) }))}<br>`
        + escapeHtml(assigned),
      { sticky: true },
    );
    polygon.addTo(layer);
  }
}

function renderRegions(): void {
  const L = leaflet.value;
  const layer = regionsLayer.value;
  if (!L || !layer) {
    return;
  }
  layer.clearLayers();
  if (!showRegions.value) {
    return;
  }
  for (const site of coveredSites.value) {
    if (site.polygon.length === 0) {
      continue;
    }
    const visible = visibleSiteIndexes.value.has(site.index);
    const region: Polygon = L.polygon(site.polygon.map(toLatLng), {
      renderer: renderer.value ?? undefined,
      color: INK,
      weight: visible ? REGION_WEIGHT : HIDDEN_REGION_WEIGHT,
      opacity: visible ? 1 : HIDDEN_REGION_OPACITY,
      fill: true,
      fillOpacity: 0,
    });
    region.bindTooltip(siteTooltip(site), { sticky: true });
    region.on('click', () => selectSite(site.index, false));
    region.addTo(layer);
  }
}

function renderHighlight(): void {
  const L = leaflet.value;
  const layer = highlightLayer.value;
  if (!L || !layer) {
    return;
  }
  layer.clearLayers();
  const site = sitesByIndex.value.get(selectedSiteIndex.value);
  if (!site) {
    return;
  }
  const radius: Circle = L.circle([site.latitude, site.longitude], {
    renderer: renderer.value ?? undefined,
    radius: props.prediction.radiusMeters,
    color: SELECTED,
    weight: REGION_WEIGHT,
    dashArray: RADIUS_DASH,
    fill: false,
    interactive: false,
  });
  radius.addTo(layer);
  if (site.polygon.length > 0) {
    L.polygon(site.polygon.map(toLatLng), {
      renderer: renderer.value ?? undefined,
      color: SELECTED,
      weight: SELECTED_WEIGHT,
      fillColor: SELECTED,
      fillOpacity: SELECTED_FILL_OPACITY,
      interactive: false,
    }).addTo(layer);
  }
}

function renderMarkers(): void {
  const L = leaflet.value;
  const layer = markersLayer.value;
  if (!L || !layer) {
    return;
  }
  layer.clearLayers();
  for (const container of visibleContainers.value) {
    const selected = container.siteIndex === selectedSiteIndex.value;
    const fill = container.outOfCoverage ? SURFACE : selected ? SELECTED : INK;
    const marker: CircleMarker = L.circleMarker([container.latitude, container.longitude], {
      renderer: renderer.value ?? undefined,
      radius: MARKER_RADIUS,
      color: container.outOfCoverage ? INK : SURFACE,
      weight: MARKER_RING,
      fillColor: fill,
      fillOpacity: 1,
    });
    marker.bindTooltip(containerTooltip(container));
    marker.on('click', () => selectSite(container.siteIndex, false));
    marker.addTo(layer);
  }
}

/**
 * Fits the map to the given containers on the population grid and their regions (the view does
 * not move when none of them is on the grid).
 */
function fitToContainers(containers: readonly DemandPredictionContainer[]): void {
  const L = leaflet.value;
  const map = mapInstance.value;
  if (!L || !map) {
    return;
  }
  const covered = containers.filter((container) => !container.outOfCoverage);
  const points: Array<[number, number]> = covered.map((container) => [container.latitude, container.longitude]);
  const siteIndexes = siteIndexesOf(covered);
  coveredSites.value
    .filter((site) => siteIndexes.has(site.index))
    .forEach((site) => site.polygon.forEach((point) => points.push(toLatLng(point))));
  if (points.length > 0) {
    map.fitBounds(L.latLngBounds(points), { padding: FIT_PADDING });
  }
}

function selectSite(siteIndex: number, pan: boolean): void {
  selectedSiteIndex.value = selectedSiteIndex.value === siteIndex ? NO_SITE : siteIndex;
  renderHighlight();
  renderMarkers();
  const site = sitesByIndex.value.get(selectedSiteIndex.value);
  if (pan && site && mapInstance.value) {
    mapInstance.value.panTo([site.latitude, site.longitude]);
  }
}

watch(filter, () => {
  if (!visibleSiteIndexes.value.has(selectedSiteIndex.value)) {
    selectedSiteIndex.value = NO_SITE;
  }
  renderRegions();
  renderHighlight();
  renderMarkers();
  fitToContainers(visibleContainers.value);
});

watch([showCells, showRegions, locale], () => render());

watch(
  () => props.prediction,
  () => {
    clearFilters();
    selectedSiteIndex.value = NO_SITE;
    render();
    fitToContainers(props.prediction.containers);
  },
);

onMounted(async () => {
  await nextTick();
  await initializeMap();
  resizeObserver = new ResizeObserver(() => mapInstance.value?.invalidateSize());
  if (mapStage.value) {
    resizeObserver.observe(mapStage.value);
  }
});

onBeforeUnmount(() => {
  resizeObserver?.disconnect();
  resizeObserver = null;
  mapInstance.value?.remove();
  mapInstance.value = null;
});
</script>

<style scoped>
.demand-prediction__tiles {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(200px, 1fr));
  gap: 12px;
  margin-bottom: 16px;
}

.demand-prediction__tile {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 12px 16px;
}

.demand-prediction__tile-label {
  font-size: 0.8rem;
  color: #666666;
}

.demand-prediction__tile-value {
  font-size: 1.5rem;
  font-weight: 600;
  color: #191919;
}

.demand-prediction__tile-value small {
  font-size: 0.85rem;
  font-weight: 400;
  color: #666666;
}

.demand-prediction__tile-value--small {
  font-size: 1rem;
}

.demand-prediction__filters {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 16px;
  margin-bottom: 12px;
}

.demand-prediction__filter {
  flex: 1 1 220px;
  max-width: 340px;
}

.demand-prediction__map-stage {
  position: relative;
  width: 100%;
  height: 520px;
  border: 1px solid rgba(11, 11, 11, 0.1);
  border-radius: 8px;
  overflow: hidden;
}

.demand-prediction__map {
  width: 100%;
  height: 100%;
}

.demand-prediction__legend {
  display: flex;
  flex-wrap: wrap;
  gap: 8px 32px;
  margin-top: 8px;
  font-size: 0.8rem;
  color: #666666;
}

.demand-prediction__legend-group {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px 14px;
}

.demand-prediction__legend-title {
  font-weight: 600;
  color: #191919;
}

.demand-prediction__legend-item {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-variant-numeric: tabular-nums;
}

.demand-prediction__swatch {
  display: inline-block;
  width: 14px;
  height: 14px;
  border-radius: 2px;
  opacity: 0.85;
}

.demand-prediction__swatch--faded {
  background: #338ced;
  opacity: 0.35;
}

.demand-prediction__line {
  display: inline-block;
  width: 18px;
  height: 0;
  border-top: 2px solid #191919;
}

.demand-prediction__line--hidden {
  border-top: 1px solid rgba(25, 25, 25, 0.25);
}

.demand-prediction__line--selected {
  border-top: 3px solid #f47230;
}

.demand-prediction__dot {
  display: inline-block;
  width: 12px;
  height: 12px;
  border-radius: 50%;
  background: #191919;
  box-shadow: 0 0 0 2px #ffffff;
}

.demand-prediction__dot--hollow {
  background: #ffffff;
  border: 2px solid #191919;
  box-shadow: none;
}

.demand-prediction__table td,
.demand-prediction__table th {
  font-variant-numeric: tabular-nums;
}

.demand-prediction__row {
  cursor: pointer;
}

.demand-prediction__row--selected {
  background: rgba(244, 114, 48, 0.12);
}
</style>
