<template>
  <v-container fluid>
    <PrimaryLoadingOverlay
      v-if="loading"
      :message="label('infrastructurePlan.show.loading', 'Cargando plan de infraestructura...')"
    />

    <v-alert
      v-else-if="executionPending"
      type="info"
      variant="tonal"
      class="ma-4"
    >
      {{ executionPendingMessage }}
      <ButtonTooltip
        color="primary"
        variant="text"
        icon="mdi-arrow-left"
        class="ml-2"
        :text="label('common.buttons.back', 'Volver')"
        :tooltip="label('common.buttons.back', 'Volver')"
        :eventclick="goBack"
      />
    </v-alert>

    <v-alert
      v-else-if="executionFailed"
      type="error"
      variant="tonal"
      class="ma-4"
    >
      {{ executionFailedMessage }}
      <ButtonTooltip
        color="primary"
        variant="text"
        icon="mdi-arrow-left"
        class="ml-2"
        :text="label('common.buttons.back', 'Volver')"
        :tooltip="label('common.buttons.back', 'Volver')"
        :eventclick="goBack"
      />
    </v-alert>

    <v-alert
      v-else-if="loadFailed"
      type="error"
      variant="tonal"
      class="ma-4"
    >
      {{ label('infrastructurePlan.show.errors.notFound', 'No se pudo cargar el plan de infraestructura.') }}
      <ButtonTooltip
        color="primary"
        variant="text"
        icon="mdi-arrow-left"
        class="ml-2"
        :text="label('common.buttons.back', 'Volver')"
        :tooltip="label('common.buttons.back', 'Volver')"
        :eventclick="goBack"
      />
    </v-alert>

    <template v-else-if="infrastructurePlan">
      <CrudLayout
        :title="title"
        icon="mdi-eye"
        :show-go-back="true"
        :go-back="goBack"
      >
        <template #title-actions>
          <ButtonTooltip
            color="primary"
            icon="mdi-pencil"
            size="default"
            variant="elevated"
            :disabled="!canOpenExecuteWithReplay"
            :eventclick="goToExecuteWithReplay"
            :text="t('infrastructurePlan.show.actions.editAsNewRun')"
            :tooltip="t('infrastructurePlan.show.actions.editAsNewRunTooltip')"
            class="ml-2"
          />
        </template>
        <InfrastructurePlanGeneralInfo :plan="infrastructurePlan" />
        <template v-if="demandPrediction">
          <v-tabs v-model="activeTab" color="primary" class="mt-4" data-testid="infrastructure-plan-tabs">
            <v-tab :value="DAILY_PLANS_TAB" prepend-icon="mdi-calendar-today">
              {{ t('infrastructurePlan.show.tabs.dailyPlans') }}
            </v-tab>
            <v-tab :value="DEMAND_PREDICTION_TAB" prepend-icon="mdi-map-legend" data-testid="demand-prediction-tab">
              {{ t('infrastructurePlan.show.tabs.demandPrediction') }}
            </v-tab>
          </v-tabs>
          <v-window v-model="activeTab" class="mt-4">
            <v-window-item :value="DAILY_PLANS_TAB">
              <DailyPlansNavigator :plan="infrastructurePlan" />
            </v-window-item>
            <v-window-item :value="DEMAND_PREDICTION_TAB">
              <DemandPredictionMap
                v-if="activeTab === DEMAND_PREDICTION_TAB"
                :prediction="demandPrediction"
              />
            </v-window-item>
          </v-window>
        </template>
        <DailyPlansNavigator v-else :plan="infrastructurePlan" />
      </CrudLayout>
    </template>
  </v-container>
</template>

<script lang="ts" setup>
import { ButtonTooltip } from '@ull-tfg/ull-tfg-vue';
import { storeToRefs } from 'pinia';
import { computed, onMounted, ref, watch } from 'vue';
import { useI18n } from 'vue-i18n';
import { useRoute } from 'vue-router';
import DailyPlansNavigator from '../../components/algorithm/DailyPlansNavigator.vue';
import DemandPredictionMap from '../../components/algorithm/DemandPredictionMap.vue';
import InfrastructurePlanGeneralInfo from '../../components/algorithm/InfrastructurePlanGeneralInfo.vue';
import CrudLayout from '../../components/common/CrudLayout.vue';
import PrimaryLoadingOverlay from '../../components/common/PrimaryLoadingOverlay.vue';
import router from '../../router/router';
import { useAlgorithmStore } from '../../stores/algorithm-store';
import { InfrastructurePlanExecutionState } from '@/domain/enumerate/infrastructure-plan-execution-state';
import { useInfrastructurePlanStore } from '../../stores/infrastructure-plan-store';

const { t, locale } = useI18n();

const route = useRoute();
const infrastructurePlanStore = useInfrastructurePlanStore();
const algorithmStore = useAlgorithmStore();
const { infrastructurePlan, demandPrediction } = storeToRefs(infrastructurePlanStore);

const DAILY_PLANS_TAB = 'daily';
const DEMAND_PREDICTION_TAB = 'demand';
const activeTab = ref(DAILY_PLANS_TAB);

const canOpenExecuteWithReplay = computed(
  () => Boolean(infrastructurePlan.value?.executionRequestJson?.trim().length),
);

const loading = ref(true);
const loadFailed = ref(false);
const title = ref(label('infrastructurePlan.show.title', 'Detalle del plan de infraestructura'));

const executionPending = computed(
  () => infrastructurePlan.value?.isExecutionInProgress() ?? false,
);

const executionPendingMessage = computed(() =>
  infrastructurePlan.value?.executionState === InfrastructurePlanExecutionState.QUEUED
    ? label('infrastructurePlan.show.execution.queued', 'This plan is queued. Return to the list and wait until it finishes.')
    : label('infrastructurePlan.show.execution.running', 'This plan is still executing. Refresh the list to see when it finishes.'),
);

const executionFailed = computed(
  () => infrastructurePlan.value?.executionState === InfrastructurePlanExecutionState.FAILED,
);

const executionFailedMessage = computed(() => {
  const reason = infrastructurePlan.value?.failureReason;
  const base = label(
    'infrastructurePlan.show.execution.failed',
    'Algorithm execution failed for this plan.',
  );
  return reason ? `${base} ${reason}` : base;
});

const loadPlan = async (id: string) => {
  if (!id) {
    loadFailed.value = true;
    loading.value = false;
    return;
  }
  loading.value = true;
  loadFailed.value = false;
  activeTab.value = DAILY_PLANS_TAB;
  await infrastructurePlanStore.getInfrastructurePlanById(id);
  loadFailed.value = !infrastructurePlan.value;
  if (infrastructurePlan.value?.executionState === InfrastructurePlanExecutionState.COMPLETED) {
    await infrastructurePlanStore.getDemandPrediction(id);
  } else {
    infrastructurePlanStore.demandPrediction = null;
  }
  setTitle();
  loading.value = false;
};

onMounted(() => {
  void loadPlan(String(route.params.id ?? ''));
});

watch(
  () => route.params.id,
  (id) => {
    void loadPlan(String(id ?? ''));
  },
);

watch(locale, () => {
  setTitle();
});

function setTitle(): void {
  title.value = label('infrastructurePlan.show.title', 'Detalle del plan de infraestructura');
}

function label(key: string, fallback: string): string {
  const translated = t(key);
  return translated === key ? fallback : translated;
}

function goBack(): void {
  router.push({ name: 'Algorithm' });
}

function goToExecuteWithReplay(): void {
  const json = infrastructurePlan.value?.executionRequestJson;
  if (!json?.trim()) {
    return;
  }
  algorithmStore.queueExecutionRequestReplay(json);
  void router.push({ name: 'ExecuteAlgorithm' });
}
</script>