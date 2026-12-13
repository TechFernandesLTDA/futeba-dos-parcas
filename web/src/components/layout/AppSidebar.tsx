import React, { useState } from 'react';
import {
  Box,
  Drawer,
  List,
  ListItemButton,
  ListItemIcon,
  ListItemText,
  ListSubheader,
  Typography,
  Tooltip,
  Badge,
  keyframes,
  Button,
  Divider,
  Avatar,
  Chip,
  Menu,
  MenuItem,
  useTheme,
} from '@mui/material';
import {
  Add as AddIcon,
  KeyboardCommandKey as KeyboardIcon,
  Search as SearchIcon,
  MoreHoriz,
  Edit as EditIcon,
} from '@mui/icons-material';
import { useNavigate, useLocation, Link as RouterLink } from 'react-router-dom';
import { useTranslation } from 'react-i18next';
import { useAuth } from '../../contexts/AuthContext';
import { useUnreadNotificationSummary } from '../../contexts/UnreadNotificationContext';
import { useReducedMotion } from '../../hooks/useReducedMotion';
import { useHapticFeedback } from '../../hooks/useHapticFeedback';
import { AppLogo } from '../common/AppLogo';
import { avatarSizes, iconSizes } from '../../theme/iconSizes';
import { getSearchShortcutTranslationKey } from '../../utils/platformShortcut';
import { md3TypeScale, getNavSelectedText } from '../../theme';
import { getNavigationGlassStyles } from '../../theme/navigationGlass';
import { navigationControlTokens } from '../../theme/navigationControls';
import { usePrefetchOnHover } from '../../hooks/useResourcePreloading';
import {
  NOTIFICATION_PULSE_CYCLES,
  shouldAnimateNotificationBell,
} from '../common/notificationBellMotion';
import {
  NAV_ITEMS,
  PRIMARY_NAV_ITEMS,
  MORE_NAV_ITEMS,
  RAIL_WIDTH_RESPONSIVE,
  DRAWER_WIDTH_RESPONSIVE,
  getActiveNavIndex,
  resolveNavItemPath,
} from '../../config/navItems';
import {
  appSidebarLayoutTokens,
  appSidebarStyles,
  getAppSidebarOverlayPlacement,
  railNavigationButtonSx,
} from './AppSidebar.styles';

const pulse = keyframes`
  0% { transform: scale(1); }
  50% { transform: scale(1.15); }
  100% { transform: scale(1); }
`;

const NOTIFICATIONS_LABEL_KEY = 'nav.notifications';
const notificationNavItem = MORE_NAV_ITEMS.find((item) => item.labelKey === NOTIFICATIONS_LABEL_KEY);
const railMoreNavItems = MORE_NAV_ITEMS.filter((item) => item.labelKey !== NOTIFICATIONS_LABEL_KEY);

export function AppSidebar() {
  const navigate = useNavigate();
  const location = useLocation();
  const { t } = useTranslation();
  const theme = useTheme();
  const { user } = useAuth();
  const { unreadCount } = useUnreadNotificationSummary();
  const userInitial = user?.name?.charAt(0).toUpperCase() || 'U';
  const reducedMotion = useReducedMotion();
  const { trigger: triggerHaptic } = useHapticFeedback();
  const prefetchHandlers = usePrefetchOnHover();
  const [moreAnchor, setMoreAnchor] = useState<HTMLElement | null>(null);

  const navigateWithHaptic = React.useCallback((path: string) => {
    triggerHaptic('light');
    navigate(path);
  }, [navigate, triggerHaptic]);

  const activeIndex = React.useMemo(
    () => getActiveNavIndex(location.pathname, location.search),
    [location.pathname, location.search],
  );
  const moreActive = railMoreNavItems.some((item) => NAV_ITEMS.indexOf(item) === activeIndex);
  const notificationsActive = notificationNavItem
    ? activeIndex === NAV_ITEMS.indexOf(notificationNavItem)
    : false;
  const searchShortcut = t(getSearchShortcutTranslationKey());
  const moreButtonId = 'app-sidebar-more-button';
  const morePopoverId = 'app-sidebar-more-menu';
  const moreOpen = moreAnchor !== null;
  const overlayPlacement = getAppSidebarOverlayPlacement(theme.direction);

  const openSearch = () => window.dispatchEvent(new Event('open-command-palette'));

  return (
    <>
      {/* ════════════════════════════════════════════════════════════
          MD RAIL (900–1199px) — ícones + captions, "Mais" em Menu
          ════════════════════════════════════════════════════════════ */}
      <Drawer
        variant="permanent"
        sx={(theme) => ({
          display: { xs: 'none', md: 'block', lg: 'none' },
          width: RAIL_WIDTH_RESPONSIVE,
          flexShrink: 0,
          height: '100%',
          '& .MuiDrawer-paper': {
            width: RAIL_WIDTH_RESPONSIVE,
            height: '100%',
            position: 'relative',
            borderInlineEnd: 1,
            borderColor: 'divider',
            ...getNavigationGlassStyles(theme, 'desktop'),
            display: 'flex',
            flexDirection: 'column',
          },
        })}
        aria-label={t('a11y.mainNav')}
      >
        <Box
          component={RouterLink}
          to="/"
          onClick={() => triggerHaptic('light')}
          sx={{ px: appSidebarLayoutTokens.railPaddingX, py: 1.5, display: 'flex', justifyContent: 'center', textDecoration: 'none', color: 'inherit' }}
          aria-label={t('nav.home')}
        >
          <AppLogo
            size="small"
            shape="circle"
            alt={t('alt.logo')}
            sx={{ width: appSidebarLayoutTokens.logoSize, height: appSidebarLayoutTokens.logoSize }}
          />
        </Box>
        <Box sx={{ px: appSidebarLayoutTokens.railPaddingX, display: 'flex', flexDirection: 'column', gap: 0.5 }}>
          <Tooltip title={t('nav.search')} placement={overlayPlacement.tooltipPlacement}>
            <ListItemButton
              onClick={openSearch}
              aria-label={t('nav.search')}
              sx={{ flexDirection: 'column', py: 1.25, borderRadius: 2 }}
            >
              <ListItemIcon sx={{ minWidth: 0, justifyContent: 'center', mb: 0.5 }}>
                <SearchIcon aria-hidden="true" sx={{ fontSize: iconSizes.lg }} />
              </ListItemIcon>
              <Typography variant="caption" color="text.secondary" noWrap>
                {t('nav.search')}
              </Typography>
            </ListItemButton>
          </Tooltip>
          <Tooltip title={t('games.createGame')} placement={overlayPlacement.tooltipPlacement}>
            <ListItemButton
              data-prefetch-route="/game/create"
              {...prefetchHandlers}
              onClick={() => navigateWithHaptic('/game/create')}
              aria-label={t('games.createGame')}
              sx={{
                flexDirection: 'column',
                py: 1.25,
                borderRadius: 2,
                bgcolor: 'primary.main',
                color: 'primary.contrastText',
                '&:hover': { bgcolor: 'primary.dark' },
              }}
            >
              <ListItemIcon sx={{ minWidth: 0, justifyContent: 'center', mb: 0.5, color: 'inherit' }}>
                <AddIcon aria-hidden="true" sx={{ fontSize: iconSizes.lg }} />
              </ListItemIcon>
              <Typography variant="caption" color="inherit" noWrap>
                {t('games.createGame')}
              </Typography>
            </ListItemButton>
          </Tooltip>
        </Box>
        <List sx={{ pt: 1, px: appSidebarLayoutTokens.railPaddingX, flex: 1, minHeight: 0, overflowY: 'auto' }}>
          {PRIMARY_NAV_ITEMS.map((item) => {
            const realIdx = NAV_ITEMS.indexOf(item);
            const active = activeIndex === realIdx;
            const destination = resolveNavItemPath(item, user?.role);
            return (
              <Tooltip key={item.labelKey} title={t(item.labelKey)} placement={overlayPlacement.tooltipPlacement}>
                <ListItemButton
                  selected={active}
                  aria-current={active ? 'page' : undefined}
                  data-prefetch-route={destination}
                  {...prefetchHandlers}
                  onClick={() => navigateWithHaptic(destination)}
                  sx={railNavigationButtonSx}
                >
                  <ListItemIcon
                    sx={{
                      minWidth: 0,
                      justifyContent: 'center',
                      mb: 0.5,
                    }}
                  >
                    {React.cloneElement(item.icon, { 'aria-hidden': true, sx: { fontSize: iconSizes.lg } })}
                  </ListItemIcon>
                  <Typography
                    variant="caption"
                    noWrap
                    sx={{
                      maxWidth: '100%',
                      fontWeight: active ? 600 : 400,
                      color: active ? getNavSelectedText(theme) : 'text.secondary',
                    }}
                  >
                    {t(item.labelKey)}
                  </Typography>
                </ListItemButton>
              </Tooltip>
            );
          })}
          {notificationNavItem && (
            <Tooltip
              title={unreadCount > 0
                ? t('nav.notificationsAria', { count: unreadCount })
                : t(notificationNavItem.labelKey)}
              placement={overlayPlacement.tooltipPlacement}
            >
              <ListItemButton
                selected={notificationsActive}
                aria-current={notificationsActive ? 'page' : undefined}
                data-prefetch-route={resolveNavItemPath(notificationNavItem, user?.role)}
                {...prefetchHandlers}
                aria-label={unreadCount > 0
                  ? t('nav.notificationsAria', { count: unreadCount })
                  : t(notificationNavItem.labelKey)}
                onClick={() => navigateWithHaptic(resolveNavItemPath(notificationNavItem, user?.role))}
                sx={railNavigationButtonSx}
              >
                <ListItemIcon
                  sx={{
                    minWidth: 0,
                    justifyContent: 'center',
                    mb: 0.5,
                    animation: shouldAnimateNotificationBell(unreadCount, reducedMotion)
                      ? `${pulse} 2s ease-in-out ${NOTIFICATION_PULSE_CYCLES}`
                      : undefined,
                  }}
                >
                  <Badge badgeContent={unreadCount} color="error" max={99} invisible={unreadCount === 0}>
                    {React.cloneElement(notificationNavItem.icon, {
                      'aria-hidden': true,
                      sx: { fontSize: iconSizes.lg },
                    })}
                  </Badge>
                </ListItemIcon>
                <Typography
                  variant="caption"
                  noWrap
                  sx={{
                    maxWidth: '100%',
                    fontWeight: notificationsActive ? 600 : 400,
                    color: notificationsActive ? getNavSelectedText(theme) : 'text.secondary',
                  }}
                >
                  {t(notificationNavItem.labelKey)}
                </Typography>
              </ListItemButton>
            </Tooltip>
          )}
          {/* #3728: "Mais" no rail md — abre Menu com itens secundários. */}
          <Tooltip title={t('nav.sectionMore')} placement={overlayPlacement.tooltipPlacement}>
            <ListItemButton
              id={moreButtonId}
              onClick={(e) => {
                triggerHaptic('light');
                setMoreAnchor(e.currentTarget);
              }}
              selected={moreOpen || moreActive}
              aria-current={moreActive ? 'page' : undefined}
              aria-haspopup="menu"
              aria-expanded={moreOpen}
              aria-controls={moreOpen ? morePopoverId : undefined}
              aria-label={t('nav.sectionMore')}
              sx={railNavigationButtonSx}
            >
              <ListItemIcon sx={{ minWidth: 0, justifyContent: 'center', mb: 0.5 }}>
                <MoreHoriz sx={{ fontSize: iconSizes.lg }} aria-hidden />
              </ListItemIcon>
              <Typography variant="caption" color="text.secondary" noWrap>
                {t('nav.sectionMore')}
              </Typography>
            </ListItemButton>
          </Tooltip>
        </List>
        <Box sx={{ px: appSidebarLayoutTokens.railPaddingX, py: 1, borderTop: 1, borderColor: 'divider' }}>
          <ListItemButton
            data-prefetch-route="/profile/edit"
            {...prefetchHandlers}
            onClick={() => navigateWithHaptic('/profile/edit')}
            sx={{ borderRadius: 2, justifyContent: 'center' }}
            aria-label={`${user?.name || t('settings.defaultUserName')} — ${t('profile.editProfile')}`}
          >
            <Avatar
              src={user?.photoUrl}
              alt={user?.name || t('settings.defaultUserName')}
              sx={{ width: avatarSizes.sidebarCompact, height: avatarSizes.sidebarCompact, bgcolor: 'primary.main', color: 'primary.contrastText' }}
            >
              {userInitial}
            </Avatar>
          </ListItemButton>
        </Box>
      </Drawer>

      {/* Menu "Mais" do rail md — o Menu MUI fornece o contrato de teclado ARIA. */}
      <Menu
        open={moreOpen}
        anchorEl={moreAnchor}
        onClose={() => setMoreAnchor(null)}
        anchorOrigin={{ vertical: 'center', horizontal: overlayPlacement.menuAnchorHorizontal }}
        transformOrigin={{ vertical: 'center', horizontal: overlayPlacement.menuTransformHorizontal }}
        MenuListProps={{
          id: morePopoverId,
          'aria-labelledby': moreButtonId,
          sx: { py: 0.5 },
        }}
        PaperProps={{
          sx: {
            minWidth: 200,
            maxHeight: 'min(70dvh, 480px)',
            overflowY: 'auto',
          },
        }}
      >
        {railMoreNavItems.map((item) => {
          const realIdx = NAV_ITEMS.indexOf(item);
          const active = activeIndex === realIdx;
          const destination = resolveNavItemPath(item, user?.role);
          return (
            <MenuItem
              key={item.labelKey}
              selected={active}
              aria-current={active ? 'page' : undefined}
              data-prefetch-route={destination}
              {...prefetchHandlers}
              onClick={() => {
                navigateWithHaptic(destination);
                setMoreAnchor(null);
              }}
              sx={{
                '&.Mui-selected': {
                  bgcolor: 'action.selected',
                  '& .MuiListItemIcon-root': { color: getNavSelectedText(theme) },
                  '& .MuiListItemText-primary': { color: getNavSelectedText(theme), fontWeight: 600 },
                },
              }}
            >
              <ListItemIcon sx={{ color: 'text.secondary', minWidth: 36 }}>
                {React.cloneElement(item.icon, { 'aria-hidden': true })}
              </ListItemIcon>
              <ListItemText primary={t(item.labelKey)} />
            </MenuItem>
          );
        })}
        <Divider />
        <MenuItem
          aria-label={t('shortcuts.openLabel')}
          onClick={() => {
            setMoreAnchor(null);
            window.dispatchEvent(new Event('open-shortcuts'));
          }}
        >
          <ListItemIcon sx={{ color: 'text.secondary', minWidth: 36 }}>
            <KeyboardIcon aria-hidden sx={appSidebarStyles.shortcutIcon} />
          </ListItemIcon>
          <ListItemText primary={t('shortcuts.title')} />
          <Chip
            label="?"
            size="small"
            variant="outlined"
            aria-hidden="true"
            sx={{ marginInlineStart: 1 }}
          />
        </MenuItem>
      </Menu>

      {/* ════════════════════════════════════════════════════════════
          LG DRAWER (1200px+) — expandido com labels, seções Primária/Mais
          ════════════════════════════════════════════════════════════ */}
      <Drawer
        variant="permanent"
        sx={(theme) => ({
          display: { xs: 'none', lg: 'block' },
          width: DRAWER_WIDTH_RESPONSIVE,
          flexShrink: 0,
          height: '100%',
          '& .MuiDrawer-paper': {
            width: DRAWER_WIDTH_RESPONSIVE,
            height: '100%',
            position: 'relative',
            borderInlineEnd: 1,
            borderColor: 'divider',
            ...getNavigationGlassStyles(theme, 'desktop'),
            display: 'flex',
            flexDirection: 'column',
          },
        })}
        aria-label={t('a11y.mainNav')}
      >
        <Box
          component={RouterLink}
          to="/"
          onClick={() => triggerHaptic('light')}
          sx={{
            px: 1.75,
            pt: 2,
            pb: 1.5,
            display: 'flex',
            alignItems: 'center',
            gap: 1.25,
            textDecoration: 'none',
            color: 'inherit',
            minWidth: 0,
          }}
          aria-label={t('nav.home')}
        >
          <AppLogo
            size="small"
            shape="circle"
            alt={t('alt.logo')}
            sx={{ width: appSidebarLayoutTokens.logoSize, height: appSidebarLayoutTokens.logoSize, flexShrink: 0 }}
          />
          <Typography
            variant="subtitle1"
            noWrap
            sx={{
              fontWeight: 800,
              fontSize: '1.02rem',
              letterSpacing: '-0.02em',
              lineHeight: 1.2,
              color: 'primary.main',
              minWidth: 0,
            }}
          >
            {t('common.appName')}
          </Typography>
        </Box>
        <Box sx={{ px: 1.5, pb: 1 }}>
          <Button
            variant="contained"
            fullWidth
            startIcon={<AddIcon />}
            data-prefetch-route="/game/create"
            {...prefetchHandlers}
            onClick={() => navigateWithHaptic('/game/create')}
            sx={{
              borderRadius: 999,
              minHeight: 40,
              py: 0.75,
              fontWeight: 700,
              letterSpacing: '-0.01em',
            }}
          >
            {t('games.createGame')}
          </Button>
        </Box>
        <Box sx={{ px: 1.5, pb: 1 }}>
          <Button
            variant="outlined"
            fullWidth
            startIcon={<SearchIcon fontSize="small" />}
            onClick={openSearch}
            sx={(t) => ({
              borderRadius: 2.5,
              minHeight: 38,
              py: 0.5,
              px: 1.25,
              justifyContent: 'flex-start',
              color: 'text.secondary',
              bgcolor: t.palette.mode === 'light' ? t.palette.surfaceContainerLow : 'action.hover',
              borderColor: 'divider',
              textTransform: 'none',
              '&:hover': {
                borderColor: 'primary.main',
                color: 'text.primary',
                bgcolor: 'background.paper',
              },
            })}
          >
            <Typography
              component="span"
              noWrap
              sx={{ ...appSidebarStyles.desktopSearchLabel, fontSize: '0.84rem' }}
            >
              {t('nav.search')}...
            </Typography>
            <Chip
              label={searchShortcut}
              size="small"
              variant="outlined"
              sx={{
                height: navigationControlTokens.shortcutChipHeight,
                ...md3TypeScale.labelMedium,
                marginInlineStart: 1,
                borderRadius: 1.5,
                bgcolor: 'background.paper',
              }}
            />
          </Button>
        </Box>
        <Divider sx={{ mx: 1.5, opacity: 0.6 }} />
        <List sx={{ py: 0.5, flex: 1, minHeight: 0, overflowY: 'auto' }}>
          <ListSubheader sx={{ ...appSidebarStyles.drawerSubheader, px: 2, pt: 1, pb: 0.25, textTransform: 'uppercase', letterSpacing: '0.06em', fontSize: '0.68rem', color: 'text.secondary' }}>
            {t('nav.sectionPrimary')}
          </ListSubheader>
          {PRIMARY_NAV_ITEMS.map((item) => {
            const realIdx = NAV_ITEMS.indexOf(item);
            const active = activeIndex === realIdx;
            const destination = resolveNavItemPath(item, user?.role);
            return (
              <Tooltip key={item.labelKey} title={t(item.labelKey)} placement={overlayPlacement.tooltipPlacement}>
                <ListItemButton
                  selected={active}
                  aria-current={active ? 'page' : undefined}
                  data-prefetch-route={destination}
                  {...prefetchHandlers}
                  onClick={() => navigateWithHaptic(destination)}
                  sx={{
                    borderRadius: 2.5,
                    mx: 1,
                    my: 0.2,
                    py: 0.65,
                    px: 1.25,
                    '&.Mui-selected': {
                      bgcolor: 'action.selected',
                      '& .MuiListItemIcon-root': { color: getNavSelectedText(theme) },
                      '& .MuiListItemText-primary': {
                        color: getNavSelectedText(theme),
                        fontWeight: 700,
                      },
                    },
                  }}
                >
                  <ListItemIcon sx={{ color: 'text.secondary', minWidth: 34 }}>
                    {React.cloneElement(item.icon, { 'aria-hidden': true, sx: { fontSize: 20 } })}
                  </ListItemIcon>
                  <ListItemText
                    primary={t(item.labelKey)}
                    primaryTypographyProps={{ variant: 'body2', fontWeight: active ? 700 : 500, noWrap: true }}
                  />
                </ListItemButton>
              </Tooltip>
            );
          })}
          <ListSubheader sx={{ ...appSidebarStyles.drawerSubheader, px: 2, pt: 1.25, pb: 0.25, textTransform: 'uppercase', letterSpacing: '0.06em', fontSize: '0.68rem', color: 'text.secondary' }}>
            {t('nav.sectionMore')}
          </ListSubheader>
          {/* #3726/#3727: seção "Mais" agora deriva de NAV_ITEMS (fonte única).
              Notifications e Messages incluídos (antes ausentes no lg). */}
          {MORE_NAV_ITEMS.map((item) => {
            const realIdx = NAV_ITEMS.indexOf(item);
            const active = activeIndex === realIdx;
            const destination = resolveNavItemPath(item, user?.role);
            const isNotifItem = item.labelKey === 'nav.notifications';
            const icon = isNotifItem ? (
              <Badge badgeContent={unreadCount} color="error" max={99} invisible={unreadCount === 0}>
                {React.cloneElement(item.icon, { 'aria-hidden': true, sx: { fontSize: 20 } })}
              </Badge>
            ) : item.icon;
            return (
              <Tooltip key={item.labelKey} title={t(item.labelKey)} placement={overlayPlacement.tooltipPlacement}>
                <ListItemButton
                  selected={active}
                  aria-current={active ? 'page' : undefined}
                  aria-label={isNotifItem && unreadCount > 0
                    ? t('nav.notificationsAria', { count: unreadCount })
                    : undefined}
                  data-prefetch-route={destination}
                  {...prefetchHandlers}
                  onClick={() => navigateWithHaptic(destination)}
                  sx={{
                    borderRadius: 2.5,
                    mx: 1,
                    my: 0.2,
                    py: 0.65,
                    px: 1.25,
                    '&.Mui-selected': {
                      bgcolor: 'action.selected',
                      '& .MuiListItemIcon-root': { color: getNavSelectedText(theme) },
                      '& .MuiListItemText-primary': {
                        color: getNavSelectedText(theme),
                        fontWeight: 700,
                      },
                    },
                  }}
                >
                  <ListItemIcon
                    sx={{
                      color: 'text.secondary',
                      minWidth: 34,
                      animation: isNotifItem && shouldAnimateNotificationBell(unreadCount, reducedMotion)
                        ? `${pulse} 2s ease-in-out ${NOTIFICATION_PULSE_CYCLES}`
                        : undefined,
                    }}
                  >
                    {isNotifItem
                      ? icon
                      : React.cloneElement(icon, { 'aria-hidden': true, sx: { fontSize: 20 } })}
                  </ListItemIcon>
                  <ListItemText
                    primary={t(item.labelKey)}
                    primaryTypographyProps={{ variant: 'body2', fontWeight: active ? 700 : 500, noWrap: true }}
                  />
                </ListItemButton>
              </Tooltip>
            );
          })}
        </List>
        {/* #2192: entrada descobrível para os atalhos de teclado. */}
        <ListItemButton
          onClick={() => window.dispatchEvent(new Event('open-shortcuts'))}
          sx={{
            ...appSidebarStyles.desktopShortcutsButton,
            borderRadius: 2.5,
            mx: 1,
            mb: 0.5,
            py: 0.6,
            px: 1.25,
          }}
          aria-label={t('shortcuts.openLabel')}
        >
          <ListItemIcon sx={{ color: 'text.secondary', minWidth: 34 }}>
            <KeyboardIcon aria-hidden sx={appSidebarStyles.shortcutIcon} />
          </ListItemIcon>
          <ListItemText
            primary={t('shortcuts.title')}
            primaryTypographyProps={{ variant: 'caption', fontWeight: 500, color: 'text.secondary', noWrap: true }}
          />
          <Chip
            label="?"
            size="small"
            variant="outlined"
            sx={{ height: navigationControlTokens.shortcutChipHeight, ...md3TypeScale.labelMedium, borderRadius: 1.5 }}
          />
        </ListItemButton>
        {/* #3733: rodapé permanece visível e leva diretamente à edição do perfil. */}
        <Box sx={{ p: 1, borderTop: 1, borderColor: 'divider' }}>
          <ListItemButton
            data-prefetch-route="/profile/edit"
            {...prefetchHandlers}
            onClick={() => navigateWithHaptic('/profile/edit')}
            aria-label={`${user?.name || t('settings.defaultUserName')} — ${t('profile.editProfile')}`}
            sx={(t) => ({
              minHeight: 54,
              borderRadius: 2.5,
              gap: 1.25,
              px: 1,
              py: 0.75,
              bgcolor: t.palette.mode === 'light' ? t.palette.surfaceContainerLow : 'action.hover',
              border: 1,
              borderColor: 'divider',
              '&:hover': {
                borderColor: 'primary.main',
                bgcolor: 'background.paper',
              },
            })}
          >
            <Avatar src={user?.photoUrl} alt={user?.name || t('settings.defaultUserName')} sx={{ width: avatarSizes.sidebar, height: avatarSizes.sidebar, bgcolor: 'primary.main' }}>
              {userInitial}
            </Avatar>
            <Box sx={{ flex: 1, minWidth: 0 }}>
              <Typography variant="body2" fontWeight={600} noWrap>
                {user?.name || t('settings.defaultUserName')}
              </Typography>
              <Typography variant="caption" color="text.secondary" noWrap sx={{ display: 'block' }}>
                {user?.email || t('profile.editProfile')}
              </Typography>
            </Box>
            <EditIcon fontSize="small" sx={{ color: 'text.secondary', flexShrink: 0 }} />
          </ListItemButton>
        </Box>
      </Drawer>
    </>
  );
}
