import { describe, expect, it } from 'vitest';
import en from '@/adapter/vuejs/locales/en.json';
import es from '@/adapter/vuejs/locales/es.json';
import { i18n } from '@/adapter/vuejs/i18n';
import { translateBackendMessage } from '@/adapter/vuejs/utils/translate-backend-error';

type Messages = { [key: string]: string | Messages };

function keysOf(messages: Messages, prefix = ''): string[] {
  return Object.entries(messages).flatMap(([key, value]) =>
    typeof value === 'string' ? [`${prefix}${key}`] : keysOf(value, `${prefix}${key}.`),
  );
}

describe('demand prediction translations', () => {
  it('defines the same keys in Spanish and English', () => {
    const sections: Array<(messages: typeof es) => Messages> = [
      (messages) => messages.algorithm.execute.step3.demandPrediction,
      (messages) => messages.infrastructurePlan.demandPrediction,
      (messages) => messages.infrastructurePlan.show.tabs,
    ];
    sections.forEach((section) => {
      const spanish = keysOf(section(es));
      expect(spanish.length).toBeGreaterThan(0);
      expect(keysOf(section(en as typeof es))).toEqual(spanish);
    });
  });

  it('translates the unavailability of the demand service', () => {
    i18n.global.locale.value = 'es';
    expect(translateBackendMessage('The demand prediction service could not accept the execution')).toBe(
      'El servicio de predicción de demanda no está disponible: inténtalo más tarde',
    );
    i18n.global.locale.value = 'en';
    expect(translateBackendMessage('The algorithm runner could not accept the execution')).toBe(
      'The algorithm runner is unavailable: try again later',
    );
    i18n.global.locale.value = 'es';
  });
});
