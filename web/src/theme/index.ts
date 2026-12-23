import { createTheme, alpha, type Theme } from '@mui/material/styles';
import { motionDuration, motionEasing } from './motion';

// Augmenta a paleta MUI com todos os 7 surface containers do MD3
declare module '@mui/material/styles' {
  interface Theme {
    shadowsCustom: Record<string, string>;
    radii: typeof radii;
  }
  interface ThemeOptions {
    shadowsCustom?: Record<string, string>;
    radii?: typeof radii;
  }
  interface Palette {
    surfaceDim: string;
    surfaceBright: string;
    surfaceContainerLowest: string;
    surfaceContainerLow: string;
    surfaceContainer: string;
    surfaceContainerHigh: string;
    surfaceContainerHighest: string;
  }
  interface PaletteOptions {
    surfaceDim?: string;
    surfaceBright?: string;
    surfaceContainerLowest?: string;
    surfaceContainerLow?: string;
    surfaceContainer?: string;
    surfaceContainerHigh?: string;
    surfaceContainerHighest?: string;
  }
}

// Cores do Futeba — primary.main ajustada para WCAG AA (4.76:1 sobre branco)
// Verde canônico vem de shared/design-tokens.json.
const primary = {
  main: '#00852A',      // ratio 4.76:1 vs #FFFFFF (passa WCAG AA)
  light: '#4ADE80',
  dark: '#005A1C',      // ratio ~7.5:1 vs branco
  contrastText: '#FFFFFF',
};

const darkPrimary = {
  main: '#4ADE80',
  light: '#86EFAC',
  dark: '#2E7D32',
  contrastText: '#000000',
};

const secondary = {
  // Escurecido para AA quando usado como texto/ícone pequeno sobre fundo claro.
  main: '#005FCC',
  light: '#5CC8FF',
  dark: '#004399',
  contrastText: '#FFFFFF',
};

const appFontFamily = 'Poppins, "Plus Jakarta Sans", "SF Pro Text", "Segoe UI", Roboto, Helvetica, Arial, sans-serif';

/**
 * #3918 / #3976 — Cor do TEXTO `primary` sobre uma superfície tingida com a
 * PRÓPRIA matiz do primary (action.selected, alpha(primary.main, N), fundo do
 * Alert severity="info", ToggleButton color="primary" selecionado, etc.).
 *
 * Ajustar a tinta do FUNDO NÃO resolve WCAG AA: tintir o fundo com o hue do
 * primary.main aproxima as duas luminâncias, e o texto #00852A fica em
 * ~4.05:1 (< 4.5:1) sobre alpha(primary.main, 0.12), ou ~4.19:1 sobre
 * alpha(primary.main, 0.08) — abaixo de AA para texto normal. A correção é
 * no TEXTO:
 *   • light  → primary.dark #005A1C  (~7.2:1 sobre a tinta, ~8.5:1 sobre branco)
 *   • dark   → primary.main #4ADE80 (já passa, 5.62:1) — mantido
 *
 * Regra GERAL (não restrita à navegação): sempre que um foreground `primary`
 * aparecer sobre um fundo tingido de primary/info, use esta função. Aplicada em:
 *   • #3918 — item de navegação selecionado (AppSidebar, MobileBottomNav,
 *             MuiBottomNavigationAction) via `getNavSelectedText` (alias abaixo)
 *   • #3976 — ToggleButtonGroup color="primary" (GameReviewQueueScreen) e
 *             <Link> dentro de <Alert severity="info"> (FeedbackOperationsScreen)
 *
 * Mesma convenção já usada em GameCard.tsx
 * (theme.palette.mode === 'dark' ? .light : .dark). Centralizar aqui evita
 * drift entre componentes.
 */
export function getPrimaryOnTint(theme: Theme): string {
  return theme.palette.mode === 'dark'
    ? theme.palette.primary.main
    : theme.palette.primary.dark;
}

/**
 * Alias semântico para o caso de navegação (#3918). Delega em `getPrimaryOnTint`
 * — mantido para não quebrar os 13 call sites de AppSidebar/MobileBottomNav/
 * BottomNavAction. Novos usos não-nav devem preferir `getPrimaryOnTint`.
 * @see getPrimaryOnTint
 */
export function getNavSelectedText(theme: Theme): string {
  return getPrimaryOnTint(theme);
}

// =============================================================================
// #2751 — Escala tipográfica MD3 como fonte única de verdade
//
// Tiers GRANDES (display*, headline*) usam clamp() responsivo:
//   clamp(mínimo, valor-fluido, máximo)
//   Base de cálculo: viewport 360px (mobile pequeno) → 1200px (desktop)
//   Slope em vw calculado como (max_rem - min_rem) / (1200 - 360) * 100
//
// Tiers title/body/label mantêm px fixos: são usados em contextos de
// leitura onde variação de tamanho prejudica escaneabilidade.
//
// Os valores alimentam a `typography` do MUI abaixo — sem duplicação de números.
// =============================================================================
export const md3TypeScale = {
  // display* — títulos hero, splash screens
  // displayLarge: 57px max → 40px min (slope ≈ 2.02vw)
  displayLarge: {
    fontSize: 'clamp(2.5rem, 1.688rem + 2.024vw, 3.5625rem)',
    lineHeight: '4rem',       // 64px — MD3 canônico
    letterSpacing: '-0.015625rem', // -0.25px
    fontWeight: 400,
  },
  // displayMedium: 45px max → 36px min (slope ≈ 1.07vw)
  displayMedium: {
    fontSize: 'clamp(2.25rem, 1.893rem + 0.893vw, 2.8125rem)',
    lineHeight: '3.25rem',    // 52px
    letterSpacing: '0rem',
    fontWeight: 400,
  },
  // displaySmall: 36px max → 30px min (slope ≈ 0.71vw)
  displaySmall: {
    fontSize: 'clamp(1.875rem, 1.607rem + 0.714vw, 2.25rem)',
    lineHeight: '2.75rem',    // 44px
    letterSpacing: '0rem',
    fontWeight: 400,
  },
  // headline* — títulos de seção e telas
  // headlineLarge: 32px max → 28px min (slope ≈ 0.48vw)
  headlineLarge: {
    fontSize: 'clamp(1.75rem, 1.554rem + 0.476vw, 2rem)',
    lineHeight: '2.5rem',     // 40px
    letterSpacing: '0rem',
    fontWeight: 600,
  },
  // headlineMedium: 28px max → 24px min (slope ≈ 0.48vw)
  headlineMedium: {
    fontSize: 'clamp(1.5rem, 1.304rem + 0.476vw, 1.75rem)',
    lineHeight: '2.25rem',    // 36px
    letterSpacing: '0rem',
    fontWeight: 600,
  },
  // headlineSmall: 24px max → 22px min (slope ≈ 0.24vw)
  headlineSmall: {
    fontSize: 'clamp(1.375rem, 1.277rem + 0.238vw, 1.5rem)',
    lineHeight: '2rem',       // 32px
    letterSpacing: '0rem',
    fontWeight: 600,
  },
  // title* — títulos de componentes (fixos para legibilidade)
  titleLarge: {
    fontSize: '1.375rem',     // 22px
    lineHeight: '1.75rem',    // 28px
    letterSpacing: '0rem',
    fontWeight: 600,
  },
  titleMedium: {
    fontSize: '1rem',         // 16px
    lineHeight: '1.5rem',     // 24px
    letterSpacing: '0.009375rem', // 0.15px
    fontWeight: 500,
  },
  titleSmall: {
    fontSize: '0.875rem',     // 14px
    lineHeight: '1.25rem',    // 20px
    letterSpacing: '0.00625rem',  // 0.1px
    fontWeight: 500,
  },
  // body* — conteúdo principal (fixos para legibilidade)
  bodyLarge: {
    fontSize: '1rem',         // 16px
    lineHeight: '1.5rem',     // 24px
    letterSpacing: '0.03125rem', // 0.5px
    fontWeight: 400,
  },
  bodyMedium: {
    fontSize: '0.875rem',     // 14px
    lineHeight: '1.25rem',    // 20px
    letterSpacing: '0.015625rem', // 0.25px
    fontWeight: 400,
  },
  bodySmall: {
    fontSize: '0.75rem',      // 12px
    lineHeight: '1rem',       // 16px
    letterSpacing: '0.025rem',    // 0.4px
    fontWeight: 400,
  },
  // label* — botões, chips, rótulos (fixos)
  labelLarge: {
    fontSize: '0.875rem',     // 14px
    lineHeight: '1.25rem',    // 20px
    letterSpacing: '0.00625rem',  // 0.1px
    fontWeight: 500,
  },
  labelMedium: {
    fontSize: '0.75rem',      // 12px
    lineHeight: '1rem',       // 16px
    letterSpacing: '0.03125rem',  // 0.5px
    fontWeight: 500,
  },
  labelSmall: {
    fontSize: '0.6875rem',    // 11px
    lineHeight: '1rem',       // 16px
    letterSpacing: '0.03125rem',  // 0.5px
    fontWeight: 500,
  },
} as const;

// Badge rarity colors — suporta nomes PT-BR (canônico do BadgeRarity) e EN (legacy).
// BADGE_DEFINITIONS usa COMUM/RARO/EPICO/LENDARIO; aliases EN ficam por compat.
export const rarityColors: Record<string, string> = {
  // PT-BR (canônico, alinhado a BadgeRarity em types/gamification.ts)
  COMUM: '#616161',
  INCOMUM: '#1B5E20',
  RARO: '#0D47A1',
  EPICO: '#9C27B0',
  LENDARIO: '#8A4B00',
  // EN aliases (legacy / fallback)
  COMMON: '#616161',
  UNCOMMON: '#1B5E20',
  RARE: '#0D47A1',
  EPIC: '#9C27B0',
  LEGENDARY: '#8A4B00',
};

// Dark-mode badge rarity variants — higher brightness for contrast on dark backgrounds
export const rarityColorsDark: Record<string, string> = {
  COMUM: '#BDBDBD',
  INCOMUM: '#66BB6A', // #2163: variante brilhante p/ dark/OLED
  RARO: '#90CAF9',
  EPICO: '#CE93D8',
  LENDARIO: '#FFB74D',
  COMMON: '#BDBDBD',
  UNCOMMON: '#66BB6A',
  RARE: '#90CAF9',
  EPIC: '#CE93D8',
  LEGENDARY: '#FFB74D',
};

// Gamification colors
// #1574: adicionados platinum e champion para centralizar cores de divisão
// #2236: gold/silver/bronze/diamond alinhados ao canônico do Android (GamificationColors em Color.kt)
//   Gold   #FFD700 = 0xFFFFD700
//   Silver #E0E0E0 = 0xFFE0E0E0
//   Bronze #CD7F32 = 0xFFCD7F32
//   Diamond #B9F2FF = 0xFFB9F2FF
// Nota: no light mode, gold (#FFD700) e silver (#E0E0E0) são cores de fundo — use
// contraste de texto via getContrastText() (threshold 4.5 desde #4056 — devolve
// texto escuro AA para os metais claros) ou a variante de TEXTO
// `gamificationColorsOnLight` abaixo quando o metal for o FOREGROUND (#4041).
export const gamificationColors = {
  gold: '#FFD700',
  silver: '#E0E0E0',
  bronze: '#CD7F32',
  diamond: '#B9F2FF',
  platinum: '#00E676',
  // champion mantém o canônico #E91E63 (pink 500) — paridade com shared/design-tokens.json
  // e Android (GamificationColors.Champion em Color.kt). É cor de FUNDO/medalha; como
  // TEXTO use a variante de foreground `gamificationColorsOnLight.champion` (#C2185B)
  // ou a dark (#F06292). Como fundo de texto pequeno o pink 500 não alcança AA
  // (4.34:1 com branco) — uso restrito a texto grande / componente gráfico (#4056).
  champion: '#E91E63',
  xp: '#9C27B0',
  level: '#00BCD4',
  mvp: '#FFD700',
  streak: '#FF5722',
};

// #1554: variantes para dark mode — mesmas cores com maior saturação/brilho para
// manter contraste adequado sobre fundos escuros (#0F172A / #1E293B)
// #2236: gold/silver/diamond usam os mesmos hex canônicos do Android (já aplicados
// na base acima). Bronze permanece clareado (#E8924A) no dark — o #CD7F32 perde
// contraste sobre fundos escuros.
// #4056: champion clareado p/ #F06292 — o #E91E63 como TEXTO sobre o paper dark
// (#1E293B) dava 3.36:1; o novo passa (4.79:1) e como fundo recebe preto (6.88:1).
export const gamificationColorsDark = {
  ...gamificationColors,
  bronze: '#E8924A',
  diamond: '#B9F2FF',
  xp: '#CE93D8',
  level: '#4DD0E1',
  streak: '#FF7043',
  champion: '#F06292',
};

// #4041: variantes de FOREGROUND para o tema light — os metais puros da paleta
// base (silver #E0E0E0 = 1.32:1, gold #FFD700 = 1.40:1 sobre branco) não são
// legíveis como cor de TEXTO sobre fundo claro. Mesmo papel que
// `gamificationColorsDark` exerce no dark: todos os tokens abaixo entregam
// >= 4.5:1 sobre background.paper (#FFFFFF) e background.default (#FCFCFC).
// Use via `getGamificationTextColors(theme)` (theme-aware) — nunca direto.
export const gamificationColorsOnLight: typeof gamificationColors = {
  gold: '#A16207',      // 4.90:1 sobre branco
  silver: '#616161',    // 6.19:1
  bronze: '#8A4B00',    // 6.80:1 (mesmo tom validado no fix Android do #4031)
  diamond: '#0E7490',   // 5.36:1
  platinum: '#00794A',  // 5.48:1
  champion: '#C2185B',  // 5.87:1
  xp: '#9C27B0',        // 6.31:1 (igual à base — já passava)
  level: '#00707F',     // 5.80:1
  mvp: '#A16207',       // 5.36:1 — mesmo matiz do gold
  streak: '#C2410C',    // 5.18:1
};

// #2707: OKLCH variants — wider gamut, perceptually uniform. Progressive
// enhancement: browsers that don't support OKLCH fall back to hex values above.
export const oklchAccent = {
  green50: 'oklch(0.95 0.04 142)',
  green500: 'oklch(0.55 0.18 142)',
  green900: 'oklch(0.28 0.10 142)',
};

// #2705: semantic shadow tokens — layered, single light-source (vertical ~2x horizontal)
export const shadowTokens = {
  card: '0 1px 2px rgba(0,0,0,0.06), 0 4px 12px rgba(0,0,0,0.04)',
  cardHover: '0 2px 4px rgba(0,0,0,0.08), 0 8px 24px rgba(0,0,0,0.06)',
  nav: '0 1px 3px rgba(0,0,0,0.06), 0 1px 2px rgba(0,0,0,0.04)',
  navTop: '0 1px 3px rgba(0,0,0,0.06), 0 1px 2px rgba(0,0,0,0.04)',
  navBottom: '0 -1px 3px rgba(0,0,0,0.06), 0 -1px 2px rgba(0,0,0,0.04)',
  dropdown: '0 4px 6px rgba(0,0,0,0.06), 0 12px 32px rgba(0,0,0,0.08)',
  overlay: '0 8px 16px rgba(0,0,0,0.08), 0 24px 48px rgba(0,0,0,0.12)',
  modal: '0 16px 32px rgba(0,0,0,0.12), 0 48px 64px rgba(0,0,0,0.16)',
  cardPremium: '0 0 0 1px rgba(0,0,0,0.04), 0 2px 4px rgba(0,0,0,0.06), 0 8px 24px rgba(0,0,0,0.04)',
};

// #3621: black-only elevation disappears against dark surfaces. A subtle
// light edge preserves the boundary while the directional black layer keeps
// the expected elevation above/below the page content.
export const darkShadowTokens = {
  ...shadowTokens,
  nav: '0 1px 0 rgba(255,255,255,0.08), 0 4px 16px rgba(0,0,0,0.35)',
  navTop: '0 1px 0 rgba(255,255,255,0.08), 0 4px 16px rgba(0,0,0,0.35)',
  navBottom: '0 -1px 0 rgba(255,255,255,0.08), 0 -4px 16px rgba(0,0,0,0.35)',
};

export const oledShadowTokens = {
  ...darkShadowTokens,
  nav: '0 1px 0 rgba(255,255,255,0.12), 0 4px 20px rgba(0,0,0,0.60)',
  navTop: '0 1px 0 rgba(255,255,255,0.12), 0 4px 20px rgba(0,0,0,0.60)',
  navBottom: '0 -1px 0 rgba(255,255,255,0.12), 0 -4px 20px rgba(0,0,0,0.60)',
};

export const radii = {
  xs: 4,
  sm: 8,
  md: 12,
  lg: 16,
  xl: 20,
  full: 999,
} as const;

export const futebaTheme = createTheme({
  palette: {
    mode: 'light',
    // #4056: threshold AA (4.5) em vez do default 3 do MUI. `getContrastText()`
    // devolve texto BRANCO quando a razão contra branco >= threshold — com o
    // default 3, metais como bronze (#CD7F32, 3.14:1) e streak (#FF5722, 3.16:1)
    // recebiam branco e reprovavam AA como fundo de badge/chip. Com 4.5 esses
    // tokens caem para texto escuro (>= 4.8:1). Nenhum contained button das
    // paletas semânticas muda de cor: todos os `main` têm razão vs branco
    // >= 4.5 (success 4.76 / error 4.98 / warning 5.02 / info 6.00).
    contrastThreshold: 4.5,
    primary,
    secondary,
    error: {
      main: '#D32F2F',
      light: '#EF5350',
      dark: '#B71C1C',
    },
    warning: {
      // Escurecido para contraste AA sobre FUNDO BRANCO (5.02:1 vs #FFFFFF).
      // #4048: atenção — como TEXTO sobre um véu de 10% da própria cor
      // (padrão `alpha(cor, 0.1)` de chip) cai para ~4.38:1 e reprova; nesse
      // caso use a variante `.dark` (#8A3A00, ~6.8:1 sobre o véu).
      main: '#B45309',
      light: '#FF9E40',
      dark: '#8A3A00',
    },
    success: {
      main: '#00852A',     // WCAG AA 4.76:1 vs branco
      light: '#4ADE80',
      dark: '#005A1C',
    },
    info: {
      main: '#005FCC',
      light: '#5CC8FF',
      dark: '#004399',
    },
    background: {
      default: '#FCFCFC',
      paper: '#FFFFFF',
    },
    text: {
      primary: '#1A1C1E',
      secondary: '#444746',
    },
    divider: '#E5E3E6',
    // #3918: tinta verde sutil do fundo selecionado (espelha o dark).
    // Sozinha NÃO garante AA — a correção efetiva está no TEXTO via
    // getNavSelectedText() (primary.dark no light). Ver comment acima.
    action: {
      selected: alpha(primary.main, 0.12),
    },
    // #2754: 7 níveis de surface container — valores canônicos de shared/design-tokens.json
    surfaceDim: '#DDD8DD',
    surfaceBright: '#FDF8FD',
    surfaceContainerLowest: '#FFFFFF',
    surfaceContainerLow: '#F7F2F7',
    surfaceContainer: '#F1ECF1',
    surfaceContainerHigh: '#EBE6EB',
    surfaceContainerHighest: '#E5E1E6',
  },
  // #2751: typography derivada de md3TypeScale (fonte única — sem duplicação de números)
  // Mapeamento MUI ↔ MD3: h1=displayLarge, h2=displayMedium, h3=displaySmall,
  // h4=headlineLarge, h5=headlineMedium, h6=headlineSmall,
  // subtitle1=titleLarge, subtitle2=titleMedium, body1=bodyLarge, body2=bodyMedium,
  // caption=labelSmall, overline=labelSmall (upper)
  typography: {
    fontFamily: appFontFamily,
    // display* — mapeados em h1-h3 com clamp() responsivo
    h1: { fontSize: md3TypeScale.displayLarge.fontSize, fontWeight: md3TypeScale.displayLarge.fontWeight, lineHeight: md3TypeScale.displayLarge.lineHeight, letterSpacing: md3TypeScale.displayLarge.letterSpacing },
    h2: { fontSize: md3TypeScale.displayMedium.fontSize, fontWeight: md3TypeScale.displayMedium.fontWeight, lineHeight: md3TypeScale.displayMedium.lineHeight, letterSpacing: md3TypeScale.displayMedium.letterSpacing },
    h3: { fontSize: md3TypeScale.displaySmall.fontSize, fontWeight: md3TypeScale.displaySmall.fontWeight, lineHeight: md3TypeScale.displaySmall.lineHeight, letterSpacing: md3TypeScale.displaySmall.letterSpacing },
    // headline* — mapeados em h4-h6 com clamp() responsivo
    h4: { fontSize: md3TypeScale.headlineLarge.fontSize, fontWeight: md3TypeScale.headlineLarge.fontWeight, lineHeight: md3TypeScale.headlineLarge.lineHeight, letterSpacing: md3TypeScale.headlineLarge.letterSpacing },
    h5: { fontSize: md3TypeScale.headlineMedium.fontSize, fontWeight: md3TypeScale.headlineMedium.fontWeight, lineHeight: md3TypeScale.headlineMedium.lineHeight, letterSpacing: md3TypeScale.headlineMedium.letterSpacing },
    h6: { fontSize: md3TypeScale.headlineSmall.fontSize, fontWeight: md3TypeScale.headlineSmall.fontWeight, lineHeight: md3TypeScale.headlineSmall.lineHeight, letterSpacing: md3TypeScale.headlineSmall.letterSpacing },
    // title* / body* — fixos para legibilidade
    subtitle1: { fontSize: md3TypeScale.titleLarge.fontSize, fontWeight: md3TypeScale.titleLarge.fontWeight, lineHeight: md3TypeScale.titleLarge.lineHeight, letterSpacing: md3TypeScale.titleLarge.letterSpacing },
    subtitle2: { fontSize: md3TypeScale.titleMedium.fontSize, fontWeight: md3TypeScale.titleMedium.fontWeight, lineHeight: md3TypeScale.titleMedium.lineHeight, letterSpacing: md3TypeScale.titleMedium.letterSpacing },
    body1: { fontSize: md3TypeScale.bodyLarge.fontSize, lineHeight: md3TypeScale.bodyLarge.lineHeight, letterSpacing: md3TypeScale.bodyLarge.letterSpacing, fontVariantNumeric: 'tabular-nums' },
    body2: { fontSize: md3TypeScale.bodyMedium.fontSize, lineHeight: md3TypeScale.bodyMedium.lineHeight, letterSpacing: md3TypeScale.bodyMedium.letterSpacing, fontVariantNumeric: 'tabular-nums' },
    button: { fontWeight: 600, textTransform: 'none' as const },
    caption: { fontSize: md3TypeScale.labelSmall.fontSize, lineHeight: md3TypeScale.labelSmall.lineHeight, letterSpacing: md3TypeScale.labelSmall.letterSpacing },
    overline: { fontSize: md3TypeScale.labelSmall.fontSize, fontWeight: md3TypeScale.labelSmall.fontWeight, letterSpacing: '0.1em', textTransform: 'uppercase' as const },
  },
  shadows: [
    'none',                                                                                          // 0
    shadowTokens.nav,                                                                                // 1 — nav/subtle
    shadowTokens.card,                                                                               // 2 — card default
    '0 2px 8px rgba(0,0,0,0.08), 0 1px 4px rgba(0,0,0,0.06)',                                     // 3
    '0 2px 10px rgba(0,0,0,0.1), 0 2px 6px rgba(0,0,0,0.06)',                                     // 4 — paper default
    '0 4px 12px rgba(0,0,0,0.1), 0 2px 8px rgba(0,0,0,0.06)',                                     // 5
    '0 4px 14px rgba(0,0,0,0.12), 0 2px 8px rgba(0,0,0,0.08)',                                    // 6
    '0 4px 14px rgba(0,0,0,0.12), 0 3px 10px rgba(0,0,0,0.08)',                                   // 7
    shadowTokens.dropdown,                                                                           // 8 — dropdown/popover
    '0 5px 6px rgba(0,0,0,0.12), 0 9px 12px rgba(0,0,0,0.08), 0 4px 18px rgba(0,0,0,0.06)',      // 9
    '0 6px 6px rgba(0,0,0,0.12), 0 10px 14px rgba(0,0,0,0.08), 0 4px 20px rgba(0,0,0,0.06)',     // 10
    '0 6px 7px rgba(0,0,0,0.12), 0 11px 15px rgba(0,0,0,0.08), 0 4px 22px rgba(0,0,0,0.08)',     // 11
    '0 7px 8px rgba(0,0,0,0.14), 0 12px 17px rgba(0,0,0,0.1), 0 5px 24px rgba(0,0,0,0.08)',      // 12
    '0 7px 8px rgba(0,0,0,0.14), 0 13px 19px rgba(0,0,0,0.1), 0 5px 26px rgba(0,0,0,0.08)',      // 13
    '0 7px 9px rgba(0,0,0,0.14), 0 14px 21px rgba(0,0,0,0.1), 0 5px 28px rgba(0,0,0,0.08)',      // 14
    '0 8px 9px rgba(0,0,0,0.14), 0 15px 22px rgba(0,0,0,0.1), 0 6px 30px rgba(0,0,0,0.08)',      // 15
    shadowTokens.overlay,                                                                            // 16 — dialog
    '0 8px 11px rgba(0,0,0,0.14), 0 17px 26px rgba(0,0,0,0.1), 0 6px 34px rgba(0,0,0,0.08)',     // 17
    '0 9px 11px rgba(0,0,0,0.14), 0 18px 28px rgba(0,0,0,0.1), 0 7px 36px rgba(0,0,0,0.1)',      // 18
    '0 9px 12px rgba(0,0,0,0.16), 0 19px 29px rgba(0,0,0,0.1), 0 7px 38px rgba(0,0,0,0.1)',      // 19
    '0 10px 13px rgba(0,0,0,0.16), 0 20px 31px rgba(0,0,0,0.1), 0 8px 40px rgba(0,0,0,0.1)',     // 20
    '0 10px 13px rgba(0,0,0,0.16), 0 21px 33px rgba(0,0,0,0.1), 0 8px 42px rgba(0,0,0,0.1)',     // 21
    '0 10px 14px rgba(0,0,0,0.16), 0 22px 35px rgba(0,0,0,0.1), 0 8px 44px rgba(0,0,0,0.12)',    // 22
    '0 11px 14px rgba(0,0,0,0.16), 0 23px 36px rgba(0,0,0,0.12), 0 9px 46px rgba(0,0,0,0.12)',   // 23
    shadowTokens.modal,                                                                              // 24 — modal max
  ] as const,
  shadowsCustom: shadowTokens,
  radii,
  // #2744: spacing unit explicito para paridade com shared/design-tokens.json.
  spacing: 8,
  // Multiplicador canônico 4px do MUI: borderRadius: 2 = 8px, 3 = 12px, 4 = 16px
  // (antes 12 gerava cantos de 24px–48px em todas as telas).
  shape: {
    borderRadius: 4,
  },
  // #1570: tokens de transição para animações consistentes entre telas
  // #2726: adota motionDuration / motionEasing do design system
  transitions: {
    duration: {
      shortest: motionDuration.short,
      shorter: motionDuration.medium,
      short: motionDuration.long,
      standard: motionDuration.medium,
      complex: motionDuration.long,
      // #2755: defaults herdados do MUI (fora do vocabulário de motion do design system)
      enteringScreen: 225,
      leavingScreen: 195,
    },
    easing: {
      easeInOut: motionEasing.standard,
      easeOut: motionEasing.decelerate,
      easeIn: motionEasing.accelerate,
      sharp: motionEasing.accelerate,
    },
  },
  components: {
    MuiButton: {
      styleOverrides: {
        root: {
          textTransform: 'none',
          fontWeight: 600,
          borderRadius: 10,
          padding: '8px 18px',
          touchAction: 'manipulation',
        },
        sizeSmall: {
          borderRadius: radii.sm,
          padding: '5px 12px',
        },
        contained: ({ theme }: { theme: import('@mui/material/styles').Theme }) => ({
          boxShadow: `0 2px 4px ${alpha(theme.palette.primary.main, 0.2)}`,
          '&:hover': {
            boxShadow: `0 4px 8px ${alpha(theme.palette.primary.main, 0.3)}`,
          },
        }),
      },
    },
    MuiIconButton: {
      styleOverrides: {
        root: {
          // Remove tap delay de 300ms no iOS Safari
          touchAction: 'manipulation',
          // WCAG: touch target minimo 44x44px
          minWidth: 44,
          minHeight: 44,
        },
      },
    },
    MuiListItemButton: {
      styleOverrides: {
        root: {
          // Remove tap delay de 300ms no iOS Safari
          touchAction: 'manipulation',
        },
      },
    },
    MuiCard: {
      styleOverrides: {
        root: ({ theme }: { theme: import('@mui/material/styles').Theme }) => ({
          borderRadius: radii.md,
          border: `1px solid ${alpha(theme.palette.divider, 0.85)}`,
          boxShadow: shadowTokens.card,
          backgroundImage: 'none',
        }),
      },
    },
    // #2230: hover/transition consistente em cards interativos (envoltos em
    // CardActionArea). Cards estáticos não são afetados. Respeita reduced-motion
    // via override global em MuiCssBaseline.
    MuiCardActionArea: {
      styleOverrides: {
        root: ({ theme }: { theme: import('@mui/material/styles').Theme }) => ({
          transition: theme.transitions.create(['transform', 'box-shadow'], {
            duration: theme.transitions.duration.shortest,
          }),
          '@media (hover: hover) and (prefers-reduced-motion: no-preference)': {
            '&:hover': {
              transform: 'translateY(-3px)',
              boxShadow: shadowTokens.cardHover,
              '& .MuiCardActionArea-focusHighlight': { opacity: 0.04 },
            },
          },
        }),
      },
    },
    MuiPaper: {
      styleOverrides: {
        root: ({ theme }: { theme: import('@mui/material/styles').Theme }) => ({
          borderRadius: radii.md,
          boxShadow: theme.shadows[4],
        }),
      },
    },
    MuiAlert: {
      styleOverrides: {
        root: {
          borderRadius: 10,
          padding: '6px 14px',
          alignItems: 'center',
        },
      },
    },
    MuiToggleButton: {
      styleOverrides: {
        root: {
          borderRadius: radii.sm,
          textTransform: 'none',
          fontWeight: 600,
        },
      },
    },
    MuiTextField: {
      styleOverrides: {
        root: ({ theme }: { theme: import('@mui/material/styles').Theme }) => ({
          '& .MuiOutlinedInput-root': {
            borderRadius: 10,
            backgroundColor: theme.palette.background.paper,
            transition: theme.transitions.create(['border-color', 'box-shadow', 'background-color'], {
              duration: theme.transitions.duration.shortest,
            }),
            '& .MuiOutlinedInput-notchedOutline': {
              borderColor: alpha(theme.palette.divider, 0.95),
            },
            '&:hover .MuiOutlinedInput-notchedOutline': {
              borderColor: alpha(theme.palette.text.primary, 0.35),
            },
            '&.Mui-focused': {
              boxShadow: `0 0 0 3px ${alpha(theme.palette.primary.main, 0.14)}`,
            },
          },
        }),
      },
    },
    MuiBottomNavigation: {
      styleOverrides: {
        // Fix #413: usar palette tokens em vez de hex hardcoded
        // Hex anteriores quebravam dark mode quando tema dinamico mudava.
        root: ({theme}: {theme: import('@mui/material/styles').Theme}) => ({
          height: 64,
          backgroundColor: theme.palette.background.paper,
          borderTop: `1px solid ${theme.palette.divider}`,
        }),
      },
    },
    MuiBottomNavigationAction: {
      styleOverrides: {
        root: ({ theme }: { theme: import('@mui/material/styles').Theme }) => ({
          '&.Mui-selected': {
            // #3918: primary.dark no light (~7.2:1 AA); primary.main no dark (5.62:1).
            color: getNavSelectedText(theme),
          },
        }),
      },
    },
    MuiChip: {
      styleOverrides: {
        root: {
          fontWeight: 500,
          borderRadius: radii.sm,
        },
        sizeSmall: {
          height: 26,
          fontSize: '0.75rem',
        },
      },
    },
    MuiFab: {
      styleOverrides: {
        root: ({ theme }: { theme: import('@mui/material/styles').Theme }) => ({
          boxShadow: `0 4px 12px ${alpha(theme.palette.primary.main, 0.3)}`,
        }),
      },
    },
    MuiAppBar: {
      styleOverrides: {
        root: ({ theme }: { theme: import('@mui/material/styles').Theme }) => ({
          boxShadow: theme.shadows[1],
        }),
      },
    },
    // #3944: avatares com iniciais (sem foto) herdavam o cinza default do MUI
    // (grey[400] light / grey[600] dark + color: background.default), que falha
    // WCAG AA: 1.83:1 no light e 3.87:1 no dark. Forçar primary.main +
    // contrastText entrega >= 4.66:1 em ambos os temas — ATENÇÃO (#4052): essa
    // garantia vale contra o `main` (light #00852A=4.76 / dark #4ADE80=~10), NÃO
    // contra o shade `.dark` (#2E7D32 no dark = 4.10 com preto): superfícies
    // pintadas com o shade `.dark` devem usar texto branco, não herdar
    // contrastText. O PlayerAvatar canônico
    // (GameCard.tsx) já aplicava isso via sx; este override cobre os 6 call
    // sites com <Avatar> cru + iniciais (GameDetail, LocationDetail,
    // GamePhotosTab, GroupDetail x2, lista de jogadores).
    //
    // #3970: o slot DEVE ser `colorDefault`, não `root`. O resolver do MUI
    // (Avatar.js) aplica `styles.root` a TODOS os avatares — com ou sem foto —
    // enquanto `styles.colorDefault` só é aplicado quando `ownerState.colorDefault`
    // é true, i.e. exatamente quando não há <img> (iniciais). Declarar em `root`
    // pintava de verde também os avatares COM foto, com efeito visível no
    // TeamBadge (objectFit:contain deixa o fundo aparecer em volta do escudo) e
    // durante o carregamento de fotos lazy. `colorDefault` mantém 100% do
    // efeito pretendido pelo #3944 e devolve os avatares com foto ao fundo
    // transparente.
    MuiAvatar: {
      styleOverrides: {
        colorDefault: ({ theme }: { theme: import('@mui/material/styles').Theme }) => ({
          backgroundColor: theme.palette.primary.main,
          color: theme.palette.primary.contrastText,
        }),
      },
    },
    // #2169: dialogs fullScreen respeitam safe-area (notch/dynamic island +
    // home indicator) centralizadamente, em vez de patch por tela (12+ dialogs).
    MuiDialog: {
      styleOverrides: {
        paper: {
          borderRadius: radii.lg,
        },
        paperFullScreen: {
          paddingTop: 'env(safe-area-inset-top, 0px)',
          paddingBottom: 'env(safe-area-inset-bottom, 0px)',
        },
      },
    },
    MuiCssBaseline: {
      styleOverrides: {
        '*, *::before, *::after': {
          boxSizing: 'border-box',
        },
        'html, body, #root': {
          width: '100%',
          minWidth: 0,
          minHeight: '100%',
          overflowX: 'clip',
          WebkitTapHighlightColor: 'transparent',
          scrollPaddingBottom: 'calc(4rem + env(safe-area-inset-bottom, 0px))',
        },
        'h1, h2, h3': {
          textWrap: 'balance',
        },
        'p': {
          textWrap: 'pretty',
        },
        // O ripple do MuiButtonBase continua sendo o feedback primário. Links e
        // controles HTML puros recebem um estado pressionado sem o flash cinza
        // proprietário do Safari (#3765).
        '@media (hover: none) and (pointer: coarse)': {
          'a[href]:not(.MuiButtonBase-root):active, button:not(.MuiButtonBase-root):active, [role="button"]:not(.MuiButtonBase-root):active': {
            opacity: 0.72,
          },
          // #4407: chips clicáveis (filtros) medem 24-37px. Em touch, amplia só a
          // área de toque para 44px (pseudo-elemento invisível), sem mudar o visual.
          // Tabs e segmented controls: o root tem overflow hidden (o pseudo-elemento
          // seria cortado), então o piso de 44px é aplicado na própria altura.
          '.MuiTab-root.MuiTab-root, .MuiToggleButton-root.MuiToggleButton-root': {
            minHeight: 44,
          },
          '.MuiChip-clickable, .MuiChip-deletable': {
            position: 'relative',
            '&::after': {
              content: '""',
              position: 'absolute',
              left: 0,
              right: 0,
              top: '50%',
              height: 'max(100%, 44px)',
              transform: 'translateY(-50%)',
            },
          },
        },
        // #4114: color-scheme precisa valer em html, body E #root — o
        // controle nativo do user agent (glifo do picker de data/hora, popup
        // de calendário/relógio, spinner de number, scrollbar interna,
        // realce de autofill) é desenhado a partir do color-scheme herdado
        // do elemento mais próximo, e body/#root têm declaração própria
        // (acima) que não herda de html.
        'html[data-resolved-theme="light"], html[data-resolved-theme="light"] body, html[data-resolved-theme="light"] #root': {
          colorScheme: 'light',
          accentColor: primary.main,
          scrollbarWidth: 'thin',
          scrollbarColor: `${alpha(darkPrimary.contrastText, 0.28)} transparent`,
        },
        'html[data-resolved-theme="light"]': {
          backgroundColor: '#FCFCFC',
        },
        'html[data-resolved-theme="dark"], html[data-resolved-theme="dark"] body, html[data-resolved-theme="dark"] #root': {
          colorScheme: 'dark',
          accentColor: darkPrimary.main,
          scrollbarWidth: 'thin',
          scrollbarColor: `${alpha(primary.contrastText, 0.28)} transparent`,
        },
        '@supports not (overflow: clip)': {
          'html, body, #root': {
            overflowX: 'hidden',
          },
        },
        'img, video, canvas, svg': {
          maxWidth: '100%',
        },
        '.MuiBox-root, .MuiStack-root, .MuiGrid-root, .MuiCard-root, .MuiPaper-root, .MuiContainer-root': {
          minWidth: 0,
        },
        '.MuiButton-root, .MuiChip-root': {
          maxWidth: '100%',
        },
        '.MuiButton-startIcon, .MuiButton-endIcon': {
          flexShrink: 0,
        },
        '.MuiTypography-root, .MuiListItemText-primary, .MuiListItemText-secondary, .MuiChip-label': {
          overflowWrap: 'anywhere',
        },
        // #2208 + 2027 perf: transição suave apenas em superfícies raiz (sem
        // seletor universal `body *`, evitando custo de style recalc em toda a
        // árvore DOM e interferência em scrollbars nativas).
        'body, .MuiPaper-root, .MuiAppBar-root, .MuiDrawer-paper, .MuiCard-root': {
          transitionProperty: 'background-color, color, border-color',
          transitionDuration: '0.2s',
          transitionTimingFunction: 'ease',
        },
        // #2725: View Transitions API — cross-fade em navegações (Chrome 111+)
        '@view-transition': {
          navigation: 'auto',
        },
        '@media (prefers-reduced-motion: reduce)': {
          '*, *::before, *::after': {
            animationDuration: '0.01ms !important',
            animationIterationCount: '1 !important',
            transitionDuration: '0.01ms !important',
            scrollBehavior: 'auto !important',
          },
          '.stagger-fade-in > *': { opacity: 1, animation: 'none' },
          '@view-transition': { navigation: 'none' },
        },
        '@keyframes fadeInUp': {
          from: { opacity: 0, transform: 'translateY(12px)' },
          to: { opacity: 1, transform: 'translateY(0)' },
        },
        '@media (prefers-reduced-motion: no-preference)': {
          '.stagger-fade-in > *': {
            opacity: 0,
            animation: `fadeInUp ${motionDuration.medium}ms ${motionEasing.decelerate} forwards`,
          },
          '.stagger-fade-in > *:nth-of-type(1)': { animationDelay: '0ms' },
          '.stagger-fade-in > *:nth-of-type(2)': { animationDelay: '40ms' },
          '.stagger-fade-in > *:nth-of-type(3)': { animationDelay: '80ms' },
          '.stagger-fade-in > *:nth-of-type(4)': { animationDelay: '120ms' },
          '.stagger-fade-in > *:nth-of-type(5)': { animationDelay: '160ms' },
          '.stagger-fade-in > *:nth-of-type(6)': { animationDelay: '200ms' },
          '.stagger-fade-in > *:nth-of-type(7)': { animationDelay: '240ms' },
          '.stagger-fade-in > *:nth-of-type(8)': { animationDelay: '280ms' },
          '.stagger-fade-in > *:nth-of-type(9)': { animationDelay: '320ms' },
          '.stagger-fade-in > *:nth-of-type(10)': { animationDelay: '360ms' },
          '.stagger-fade-in > *:nth-of-type(11)': { animationDelay: '400ms' },
          '.stagger-fade-in > *:nth-of-type(12)': { animationDelay: '400ms' },
        },
        '.MuiCard-root': {
          contentVisibility: 'auto',
          containIntrinsicSize: 'auto 200px',
        },
        '.MuiTypography-noWrap': {
          textOverflow: 'ellipsis',
        },
        // #2706: cap max-width for readability on wide surfaces (~68ch)
        '.MuiTypography-body1, .MuiTypography-body2': {
          maxWidth: '68ch',
        },
        // #2240: foco visível consistente para usuários de teclado (WCAG 2.4.7).
        // #3734: focus-ring referencia o token de palette (primary.dark) em vez
        // de hex hardcoded — garante consistência se a palette mudar.
        body: {
          '--futeba-focus-ring': primary.dark,
        },
        ':focus-visible': {
          outline: `3px solid var(--futeba-focus-ring, ${primary.dark})`,
          outlineOffset: '2px',
          borderRadius: `${radii.xs}px`,
        },
        // #2739: prefers-reduced-transparency — desabilita glass (blur/backdrop-filter)
        '@media (prefers-reduced-transparency: reduce)': {
          '.MuiDrawer-paper, .MuiAppBar-root, .MuiPaper-root[style*="backdrop-filter"]': {
            backdropFilter: 'none !important',
          },
        },
        // #2739: prefers-contrast — reforça bordas e texto
        '@media (prefers-contrast: more)': {
          '.MuiDivider-root': { borderColor: 'currentColor', opacity: 0.5 },
          '.MuiOutlinedInput-notchedOutline': { borderColor: 'currentColor', opacity: 0.6 },
        },
        // #2739: forced-colors — anéis de foco e UI essencial
        '@media (forced-colors: active)': {
          '.MuiButton-contained': { border: '2px solid ButtonText' },
          '.MuiChip-root': { border: '1px solid ButtonText' },
          ':focus-visible': { outline: '3px solid Highlight' },
        },
        // #2707: OKLCH progressive enhancement — browsers with OKLCH support
        // get perceptually uniform green accent via CSS custom properties.
        '@supports (color: oklch(0 0 0))': {
          ':root': {
            '--primary-oklch': oklchAccent.green500,
            '--primary-light-oklch': oklchAccent.green50,
            '--primary-dark-oklch': oklchAccent.green900,
          },
        },
        // #2707: P3 wide-gamut support for displays like Apple XDR / OLED HDR.
        '@media (color-gamut: p3)': {
          ':root': {
            '--accent-p3': 'color(display-p3 0 0.53 0.16)',
          },
        },
        // #2177: padding inferior do #mobile-shell removido. O spacer dentro
        // de MobileBottomNav (height = bottomBarHeight + safe-area) já reserva
        // o espaço; a regra aqui duplicava o padding (~128px + 2x safe-area).
      },
    },
  },
});

// Dark theme
export const futebaDarkTheme = createTheme({
  ...futebaTheme,
  shadowsCustom: darkShadowTokens,
  palette: {
    mode: 'dark',
    // #4056: mesmo threshold AA do light (ver comentário no futebaTheme).
    contrastThreshold: 4.5,
    primary: darkPrimary,
    secondary: {
      main: '#5CC8FF',
      light: '#90CAF9',
      dark: '#3A8FC4',
      contrastText: '#000000',
    },
    background: {
      default: '#0F172A',
      paper: '#1E293B',
    },
    text: {
      primary: '#F1F5F9',
      secondary: '#B0BEC5',
    },
    error: { main: '#FFB4AB', light: '#FFCDD2', dark: '#C56560' },
    warning: { main: '#FF9E40', light: '#FFCC80', dark: '#CC7A2F' },
    success: { main: '#66BB6A', light: '#81C784', dark: '#2E7D32' },
    info: { main: '#5CC8FF', light: '#90CAF9', dark: '#3A8FC4' },
    action: {
      selected: alpha(darkPrimary.main, 0.18),
    },
    divider: '#334155',
    // #2754: 7 níveis de surface container dark — valores canônicos de shared/design-tokens.json
    surfaceDim: '#0F1114',
    surfaceBright: '#36393E',
    surfaceContainerLowest: '#0A0C0E',
    surfaceContainerLow: '#15191C',
    surfaceContainer: '#1A1D21',
    surfaceContainerHigh: '#24282C',
    surfaceContainerHighest: '#2F3337',
  },
  components: {
    ...futebaTheme.components,
    // #2240: no dark/OLED o anel de foco verde-escuro não contrasta com o fundo
    // navy. Sobrescreve --futeba-focus-ring com verde claro (>= 3:1 em #0F172A)
    // preservando as demais regras do baseline.
    MuiCssBaseline: {
      styleOverrides: {
        ...(futebaTheme.components?.MuiCssBaseline?.styleOverrides as Record<string, unknown>),
        body: {
          '--futeba-focus-ring': darkPrimary.light,
        },
      },
    },
    MuiCard: {
      styleOverrides: {
        root: ({ theme }: { theme: import('@mui/material/styles').Theme }) => ({
          backgroundColor: theme.palette.background.paper,
          borderRadius: theme.radii.md,
          border: `1px solid ${alpha(theme.palette.divider, 0.5)}`,
          boxShadow: shadowTokens.card,
        }),
      },
    },
    // #2705: dark-mode shadows use surface tint (light gradient on dark bg)
    // instead of pure-black rgba which disappears on #0F172A
    MuiPaper: {
      styleOverrides: {
        root: ({ theme }: { theme: import('@mui/material/styles').Theme }) => ({
          borderRadius: theme.radii.md,
          boxShadow: `0 1px 3px ${alpha(theme.palette.common.black, 0.2)}, 0 4px 16px ${alpha(theme.palette.common.black, 0.15)}`,
          backgroundImage: `linear-gradient(${alpha(theme.palette.common.white, 0.035)}, ${alpha(theme.palette.common.white, 0)})`,
        }),
      },
    },
    MuiAppBar: {
      styleOverrides: {
        root: ({ theme }: { theme: import('@mui/material/styles').Theme }) => ({
          boxShadow: `0 1px 3px ${alpha(theme.palette.common.black, 0.2)}, 0 4px 12px ${alpha(theme.palette.common.black, 0.12)}`,
        }),
      },
    },
    // Button/Fab usavam constante `primary.main` (verde light #00852A) — no dark precisa o primary do tema (#4ADE80)
    MuiButton: {
      styleOverrides: {
        contained: ({ theme }: { theme: import('@mui/material/styles').Theme }) => ({
          // #3734: alpha() em vez de hex-alpha suffix hack (cross-browser safe).
          boxShadow: `0 2px 4px ${alpha(theme.palette.primary.main, 0.2)}`,
          '&:hover': {
            boxShadow: `0 4px 8px ${alpha(theme.palette.primary.main, 0.3)}`,
          },
          // #4052: o hover contained do MUI escurece o fundo para o shade `.dark`
          // (primary/success → #2E7D32 no dark) mantendo o contrastText pensado
          // para o `main` (#000000, ~10:1 sobre #4ADE80) — que cai para 4.10:1.
          // Ex.: botão "Usar localização atual" (/players/nearby, /public-games).
          // Branco sobre o shade dark devolve >= 5.13:1. Só primary e success:
          // os shades `.dark` de secondary/error/warning/info passam com preto
          // (>= 5.4:1).
          '&.MuiButton-containedPrimary:hover, &.MuiButton-containedSuccess:hover': {
            color: theme.palette.common.white,
          },
        }),
      },
    },
    MuiFab: {
      styleOverrides: {
        root: ({ theme }: { theme: import('@mui/material/styles').Theme }) => ({
          boxShadow: `0 4px 12px ${alpha(theme.palette.primary.main, 0.3)}`,
        }),
      },
    },
    MuiBottomNavigationAction: {
      styleOverrides: {
        root: ({ theme }: { theme: import('@mui/material/styles').Theme }) => ({
          '&.Mui-selected': {
            // #3918: primary.dark no light (~7.2:1 AA); primary.main no dark (5.62:1).
            color: getNavSelectedText(theme),
          },
        }),
      },
    },
    MuiBottomNavigation: {
      styleOverrides: {
        // Fix #413: dark mode também usa palette tokens
        root: ({theme}: {theme: import('@mui/material/styles').Theme}) => ({
          backgroundColor: theme.palette.background.paper,
          borderTop: `1px solid ${theme.palette.divider}`,
        }),
      },
    },
    // Fix #1475: Dialog Paper must use dark background.paper in dark mode
    MuiDialog: {
      styleOverrides: {
        paper: ({ theme }: { theme: import('@mui/material/styles').Theme }) => ({
          backgroundColor: theme.palette.background.paper,
          borderRadius: theme.radii.lg,
          boxShadow: theme.shadows[16],
        }),
        // #2169: safe-area em fullScreen (este bloco sobrescreve o spread do
        // light theme, então o paperFullScreen precisa ser redeclarado aqui).
        paperFullScreen: {
          paddingTop: 'env(safe-area-inset-top, 0px)',
          paddingBottom: 'env(safe-area-inset-bottom, 0px)',
        },
      },
    },
    MuiTextField: {
      styleOverrides: {
        root: ({ theme }: { theme: import('@mui/material/styles').Theme }) => ({
          '& .MuiOutlinedInput-root': {
            borderRadius: 10,
            '& .MuiOutlinedInput-notchedOutline': {
              borderColor: theme.palette.divider,
            },
          },
        }),
      },
    },
    // #3944: declarado explicitamente no dark (não confiar só no spread do
    // light) — a função resolve contra este theme, então primary.main vira
    // #4ADE80 e contrastText #000000, mantendo >= 4.66:1 CONTRA O `main`
    // (~10:1 aqui; #4052: contra o shade `.dark` #2E7D32 preto dá 4.10 — o
    // contraste do texto sobre o shade dark é tratado no hover do MuiButton).
    // #3970: slot `colorDefault` (não `root`) para NÃO pintar avatares com foto
    // — ver comentário no light theme acima.
    MuiAvatar: {
      styleOverrides: {
        colorDefault: ({ theme }: { theme: import('@mui/material/styles').Theme }) => ({
          backgroundColor: theme.palette.primary.main,
          color: theme.palette.primary.contrastText,
        }),
      },
    },
  },
});

export const futebaDarkOledTheme = createTheme({
  ...futebaDarkTheme,
  shadowsCustom: oledShadowTokens,
  palette: {
    ...futebaDarkTheme.palette,
    background: {
      default: '#000000',
      paper: '#0A0A0A',
    },
    divider: '#1F2937',
    // #2754: OLED — superfícies ultra-escuras (desviadas dos tokens canônicos
    // para evitar luz em display OLED; os tokens dark são usados no dark theme)
    surfaceDim: '#000000',
    surfaceBright: '#1A1A1A',
    surfaceContainerLowest: '#000000',
    surfaceContainerLow: '#0A0A0A',
    surfaceContainer: '#101010',
    surfaceContainerHigh: '#171717',
    surfaceContainerHighest: '#1F1F1F',
  },
  // #2705: OLED shadows use tint-based elevation (subtle light) to work on near-black
  components: {
    ...futebaDarkTheme.components,
    MuiPaper: {
      styleOverrides: {
        root: ({ theme }: { theme: import('@mui/material/styles').Theme }) => ({
          borderRadius: theme.radii.md,
          boxShadow: `0 1px 3px ${alpha(theme.palette.common.black, 0.3)}, 0 4px 16px ${alpha(theme.palette.common.black, 0.25)}`,
          backgroundImage: `linear-gradient(${alpha(theme.palette.common.white, 0.05)}, ${alpha(theme.palette.common.white, 0)})`,
        }),
      },
    },
    MuiCard: {
      styleOverrides: {
        root: ({ theme }: { theme: import('@mui/material/styles').Theme }) => ({
          backgroundColor: theme.palette.background.paper,
          borderRadius: theme.radii.md,
          border: `1px solid ${alpha(theme.palette.divider, 0.65)}`,
          boxShadow: `0 1px 3px ${alpha(theme.palette.common.black, 0.3)}, 0 4px 16px ${alpha(theme.palette.common.black, 0.2)}`,
        }),
      },
    },
    MuiAppBar: {
      styleOverrides: {
        root: ({ theme }: { theme: import('@mui/material/styles').Theme }) => ({
          boxShadow: `0 1px 3px ${alpha(theme.palette.common.black, 0.4)}, 0 4px 12px ${alpha(theme.palette.common.black, 0.3)}`,
        }),
      },
    },
  },
});

// Re-exporta tokens de animação para que importadores de theme/index.ts
// não precisem importar de theme/motion.ts separadamente.
export { motionTokens, motionDuration, motionEasing, motion } from './motion';
