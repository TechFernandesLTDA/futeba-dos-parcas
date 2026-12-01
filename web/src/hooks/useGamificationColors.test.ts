// @vitest-environment jsdom
import React from 'react';
import { describe, it, expect } from 'vitest';
import { renderHook } from '@testing-library/react';
import { ThemeProvider } from '@mui/material/styles';
import {
  futebaTheme,
  futebaDarkTheme,
  futebaDarkOledTheme,
  gamificationColors,
  gamificationColorsDark,
  gamificationColorsOnLight,
} from '../theme';
import { useGamificationColors, useGamificationTextColors } from './useGamificationColors';

function makeWrapper(theme: typeof futebaTheme) {
  return function ThemeWrapper({ children }: { children: React.ReactNode }) {
    return React.createElement(ThemeProvider, { theme }, children);
  };
}

describe('useGamificationColors', () => {
  it('retorna gamificationColors no tema light', () => {
    const { result } = renderHook(() => useGamificationColors(), {
      wrapper: makeWrapper(futebaTheme),
    });
    expect(result.current).toEqual(gamificationColors);
  });

  it('retorna gamificationColorsDark nos temas dark e OLED', () => {
    const { result: darkResult } = renderHook(() => useGamificationColors(), {
      wrapper: makeWrapper(futebaDarkTheme),
    });
    expect(darkResult.current).toEqual(gamificationColorsDark);

    const { result: oledResult } = renderHook(() => useGamificationColors(), {
      wrapper: makeWrapper(futebaDarkOledTheme),
    });
    expect(oledResult.current).toEqual(gamificationColorsDark);
  });

  it('mantém referência memoizada entre re-renders no mesmo modo e atualiza ao mudar modo', () => {
    let activeTheme = futebaTheme;
    const { result, rerender } = renderHook(() => useGamificationColors(), {
      wrapper: ({ children }: { children: React.ReactNode }) =>
        React.createElement(ThemeProvider, { theme: activeTheme }, children),
    });

    const firstLight = result.current;
    rerender();
    expect(result.current).toBe(firstLight);

    activeTheme = futebaDarkTheme;
    rerender();
    expect(result.current).toEqual(gamificationColorsDark);
    expect(result.current).not.toBe(firstLight);
  });
});

describe('useGamificationTextColors', () => {
  it('retorna gamificationColorsOnLight no tema light para garantir contraste AA', () => {
    const { result } = renderHook(() => useGamificationTextColors(), {
      wrapper: makeWrapper(futebaTheme),
    });
    expect(result.current).toEqual(gamificationColorsOnLight);
  });

  it('retorna gamificationColorsDark nos temas dark e OLED', () => {
    const { result: darkResult } = renderHook(() => useGamificationTextColors(), {
      wrapper: makeWrapper(futebaDarkTheme),
    });
    expect(darkResult.current).toEqual(gamificationColorsDark);

    const { result: oledResult } = renderHook(() => useGamificationTextColors(), {
      wrapper: makeWrapper(futebaDarkOledTheme),
    });
    expect(oledResult.current).toEqual(gamificationColorsDark);
  });
});
