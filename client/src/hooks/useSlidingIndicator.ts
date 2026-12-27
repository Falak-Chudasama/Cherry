import { CSSProperties, useCallback, useEffect, useMemo, useRef, useState } from 'react';

export interface SlidingIndicatorStyle {
  left: number;
  top: number;
  width: number;
  height: number;
  opacity: number;
}

export interface UseSlidingIndicatorOptions {
  deps?: readonly unknown[];
  enabled?: boolean;
  disabled?: boolean;
  onSelect?: (key: string) => void;
  itemColors?: Record<string, string>;
}

interface MeasuredItem {
  key: string;
  left: number;
  top: number;
  width: number;
  height: number;
  center: number;
}

interface DragState {
  style: SlidingIndicatorStyle;
  hoveredKey: string | null;
  weights: Record<string, number>;
  backgroundColor?: string;
}

const DRAG_THRESHOLD_PX = 4;

function parseHexColor(hex: string): [number, number, number] {
  const clean = hex.replace('#', '').trim();
  if (clean.length === 3) {
    const r = parseInt(clean[0] + clean[0], 16);
    const g = parseInt(clean[1] + clean[1], 16);
    const b = parseInt(clean[2] + clean[2], 16);
    return [r, g, b];
  }
  const num = parseInt(clean.slice(0, 6), 16);
  return [(num >> 16) & 255, (num >> 8) & 255, num & 255];
}

export function lerpColor(hexA: string, hexB: string, t: number): string {
  const clamped = Math.max(0, Math.min(1, t));
  const [r1, g1, b1] = parseHexColor(hexA);
  const [r2, g2, b2] = parseHexColor(hexB);
  const r = Math.round(r1 + (r2 - r1) * clamped);
  const g = Math.round(g1 + (g2 - g1) * clamped);
  const b = Math.round(b1 + (b2 - b1) * clamped);
  return `rgb(${r}, ${g}, ${b})`;
}

/**
 * Tracks the active item inside a segmented selector, computes GPU-accelerated
 * coordinates for a sliding pill, and provides drag-to-slide + velocity snap
 * with continuous position, color, and text interpolation.
 */
export function useSlidingIndicator(
  activeKey: string,
  options: UseSlidingIndicatorOptions = {}
) {
  const { deps = [], enabled = true, disabled = false, onSelect, itemColors } = options;

  const containerRef = useRef<HTMLDivElement>(null);
  const itemRefs = useRef<Record<string, HTMLElement | null>>({});
  const activeKeyRef = useRef(activeKey);
  activeKeyRef.current = activeKey;

  const onSelectRef = useRef(onSelect);
  onSelectRef.current = onSelect;

  const disabledRef = useRef(disabled);
  disabledRef.current = disabled;

  const itemColorsRef = useRef(itemColors);
  itemColorsRef.current = itemColors;

  const [baseStyle, setBaseStyle] = useState<SlidingIndicatorStyle>({
    left: 0,
    top: 0,
    width: 0,
    height: 0,
    opacity: 0,
  });
  const [isReady, setIsReady] = useState(false);
  const [dragState, setDragState] = useState<DragState | null>(null);

  const isDraggingRef = useRef(false);
  const suppressClickRef = useRef(false);

  const getMeasuredItems = useCallback((): MeasuredItem[] => {
    const items: MeasuredItem[] = [];
    for (const [key, el] of Object.entries(itemRefs.current)) {
      if (!el || !el.isConnected) continue;
      const left = el.offsetLeft;
      const top = el.offsetTop;
      const width = el.offsetWidth;
      const height = el.offsetHeight;
      items.push({
        key,
        left,
        top,
        width,
        height,
        center: left + width / 2,
      });
    }
    items.sort((a, b) => a.left - b.left);
    return items;
  }, []);

  const update = useCallback(() => {
    if (isDraggingRef.current) return;
    const el = itemRefs.current[activeKeyRef.current];
    if (el && el.isConnected && containerRef.current) {
      setBaseStyle({
        left: el.offsetLeft,
        top: el.offsetTop,
        width: el.offsetWidth,
        height: el.offsetHeight,
        opacity: 1,
      });
    } else {
      setBaseStyle((prev) => ({ ...prev, opacity: 0 }));
    }
  }, []);

  useEffect(() => {
    if (!enabled) {
      setIsReady(false);
      isDraggingRef.current = false;
      setDragState(null);
      return;
    }

    update();
    const t1 = window.setTimeout(() => {
      setIsReady(true);
      update();
    }, 50);
    const t2 = window.setTimeout(update, 220);

    window.addEventListener('resize', update);
    return () => {
      window.clearTimeout(t1);
      window.clearTimeout(t2);
      window.removeEventListener('resize', update);
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [activeKey, enabled, update, ...deps]);

  useEffect(() => {
    const container = containerRef.current;
    if (!container || !enabled) return;

    container.style.touchAction = 'pan-y';
    container.style.userSelect = 'none';

    const handleNativeDragStart = (e: DragEvent) => {
      e.preventDefault();
    };

    const handleClickCapture = (e: MouseEvent) => {
      if (suppressClickRef.current) {
        e.preventDefault();
        e.stopPropagation();
        suppressClickRef.current = false;
      }
    };

    const handlePointerDown = (downEvent: PointerEvent) => {
      if (disabledRef.current) return;
      if (downEvent.pointerType === 'mouse' && downEvent.button !== 0) return;

      const items = getMeasuredItems();
      if (items.length < 2) return;

      const containerRect = container.getBoundingClientRect();
      const startClientX = downEvent.clientX;
      const startLocalX = startClientX - containerRect.left;

      const activeItem = items.find((item) => item.key === activeKeyRef.current) || items[0];
      const startedOnActive =
        startLocalX >= activeItem.left && startLocalX <= activeItem.left + activeItem.width;

      const grabRatio = startedOnActive
        ? Math.max(0, Math.min(1, (startLocalX - activeItem.left) / Math.max(1, activeItem.width)))
        : 0.5;

      let dragActivated = false;
      let latestLeft = activeItem.left;
      let latestWidth = activeItem.width;
      const samples: Array<{ x: number; t: number }> = [{ x: startClientX, t: performance.now() }];
      const previousCursor = document.body.style.cursor;

      const findNearestItem = (targetCenter: number): MeasuredItem => {
        let best = items[0];
        let bestDist = Infinity;
        for (const item of items) {
          const dist = Math.abs(item.center - targetCenter);
          if (dist < bestDist) {
            bestDist = dist;
            best = item;
          }
        }
        return best;
      };

      const computeWidthAtCenter = (center: number): number => {
        if (center <= items[0].center) return items[0].width;
        const last = items[items.length - 1];
        if (center >= last.center) return last.width;

        for (let i = 0; i < items.length - 1; i++) {
          const a = items[i];
          const b = items[i + 1];
          if (center >= a.center && center <= b.center) {
            const span = Math.max(1, b.center - a.center);
            const t = (center - a.center) / span;
            return a.width + (b.width - a.width) * t;
          }
        }
        return activeItem.width;
      };

      const computeColorAtCenter = (center: number): string | undefined => {
        const colors = itemColorsRef.current;
        if (!colors) return undefined;

        if (center <= items[0].center) return colors[items[0].key];
        const last = items[items.length - 1];
        if (center >= last.center) return colors[last.key];

        for (let i = 0; i < items.length - 1; i++) {
          const a = items[i];
          const b = items[i + 1];
          if (center >= a.center && center <= b.center) {
            const colorA = colors[a.key];
            const colorB = colors[b.key];
            if (colorA && colorB) {
              const span = Math.max(1, b.center - a.center);
              const t = (center - a.center) / span;
              return lerpColor(colorA, colorB, t);
            }
            return colorA || colorB;
          }
        }
        return colors[activeItem.key];
      };

      const updateDraggedPosition = (clientX: number) => {
        const localX = clientX - containerRect.left;
        const approxCenter = Math.max(
          items[0].center,
          Math.min(items[items.length - 1].center, localX + (0.5 - grabRatio) * activeItem.width)
        );
        const interpWidth = computeWidthAtCenter(approxCenter);
        let desiredLeft = localX - grabRatio * interpWidth;

        const minLeft = items[0].left;
        const last = items[items.length - 1];
        const maxLeft = last.left + last.width - interpWidth;

        if (desiredLeft < minLeft) {
          const overscroll = minLeft - desiredLeft;
          desiredLeft = minLeft - (overscroll / (1 + overscroll / 18)) * 0.35;
        } else if (desiredLeft > maxLeft) {
          const overscroll = desiredLeft - maxLeft;
          desiredLeft = maxLeft + (overscroll / (1 + overscroll / 18)) * 0.35;
        }

        latestLeft = desiredLeft;
        latestWidth = interpWidth;

        // Clamp within track bounds when computing overlap weights and blended color
        const boundedLeft = Math.max(minLeft, Math.min(maxLeft, desiredLeft));
        const boundedRight = boundedLeft + interpWidth;
        const pillCenter = boundedLeft + interpWidth / 2;
        const nearest = findNearestItem(pillCenter);

        const weights: Record<string, number> = {};
        for (const item of items) {
          const overlap = Math.max(
            0,
            Math.min(boundedRight, item.left + item.width) - Math.max(boundedLeft, item.left)
          );
          weights[item.key] = Math.max(0, Math.min(1, overlap / Math.max(1, item.width)));
        }

        setDragState({
          style: {
            left: desiredLeft,
            top: activeItem.top,
            width: interpWidth,
            height: activeItem.height,
            opacity: 1,
          },
          hoveredKey: nearest.key,
          weights,
          backgroundColor: computeColorAtCenter(pillCenter),
        });
      };

      const handlePointerMove = (moveEvent: PointerEvent) => {
        const dx = moveEvent.clientX - startClientX;
        if (!dragActivated) {
          if (Math.abs(dx) < DRAG_THRESHOLD_PX) return;
          dragActivated = true;
          isDraggingRef.current = true;
          suppressClickRef.current = true;
          document.body.style.cursor = 'grabbing';
        }

        const now = performance.now();
        samples.push({ x: moveEvent.clientX, t: now });
        while (samples.length > 2 && now - samples[0].t > 90) {
          samples.shift();
        }

        updateDraggedPosition(moveEvent.clientX);
      };

      const cleanupListeners = () => {
        window.removeEventListener('pointermove', handlePointerMove);
        window.removeEventListener('pointerup', handlePointerEnd);
        window.removeEventListener('pointercancel', handlePointerEnd);
        document.body.style.cursor = previousCursor;
      };

      const handlePointerEnd = () => {
        cleanupListeners();
        if (!dragActivated) return;

        let velocityPxPerMs = 0;
        if (samples.length >= 2) {
          const first = samples[0];
          const last = samples[samples.length - 1];
          const dt = Math.max(1, last.t - first.t);
          velocityPxPerMs = Math.max(-1.2, Math.min(1.2, (last.x - first.x) / dt));
        }

        const currentCenter = latestLeft + latestWidth / 2;
        const projectedCenter = Math.max(
          items[0].center,
          Math.min(items[items.length - 1].center, currentCenter + velocityPxPerMs * 75)
        );

        const targetItem = findNearestItem(projectedCenter);

        isDraggingRef.current = false;
        setDragState(null);
        setBaseStyle({
          left: targetItem.left,
          top: targetItem.top,
          width: targetItem.width,
          height: targetItem.height,
          opacity: 1,
        });

        if (targetItem.key !== activeKeyRef.current) {
          onSelectRef.current?.(targetItem.key);
        }

        window.setTimeout(() => {
          suppressClickRef.current = false;
        }, 0);
      };

      window.addEventListener('pointermove', handlePointerMove);
      window.addEventListener('pointerup', handlePointerEnd);
      window.addEventListener('pointercancel', handlePointerEnd);
    };

    container.addEventListener('dragstart', handleNativeDragStart);
    container.addEventListener('click', handleClickCapture, true);
    container.addEventListener('pointerdown', handlePointerDown);

    return () => {
      container.removeEventListener('dragstart', handleNativeDragStart);
      container.removeEventListener('click', handleClickCapture, true);
      container.removeEventListener('pointerdown', handlePointerDown);
    };
  }, [enabled, getMeasuredItems]);

  const setItemRef = useCallback(
    (key: string) => (el: HTMLElement | null) => {
      if (el) {
        itemRefs.current[key] = el;
      } else {
        delete itemRefs.current[key];
      }
    },
    []
  );

  const isDragging = dragState !== null;
  const activeStyle = dragState ? dragState.style : baseStyle;
  const pillBackgroundColor = dragState
    ? dragState.backgroundColor
    : itemColors?.[activeKey];

  const pillStyle = useMemo<CSSProperties>(
    () => ({
      transform: `translate3d(${activeStyle.left}px, ${activeStyle.top}px, 0)`,
      width: `${activeStyle.width}px`,
      height: `${activeStyle.height}px`,
      opacity: activeStyle.opacity,
      willChange: 'transform, width, background-color',
      ...(pillBackgroundColor ? { backgroundColor: pillBackgroundColor } : {}),
      transition: !isReady
        ? 'none'
        : isDragging
        ? 'none'
        : 'transform 320ms cubic-bezier(0.22, 1.08, 0.36, 1), width 320ms cubic-bezier(0.22, 1.08, 0.36, 1), background-color 320ms ease-out, border-color 320ms ease-out, opacity 200ms ease-out',
    }),
    [activeStyle, pillBackgroundColor, isReady, isDragging]
  );

  const getItemTextStyle = useCallback(
    (key: string, activeHex: string, inactiveHex: string): CSSProperties => {
      if (!dragState) {
        return {
          color: key === activeKeyRef.current ? activeHex : inactiveHex,
        };
      }
      const weight = dragState.weights[key] ?? 0;
      return {
        color: lerpColor(inactiveHex, activeHex, weight),
        transition: 'none',
      };
    },
    [dragState]
  );

  return {
    containerRef,
    setItemRef,
    style: activeStyle,
    pillStyle,
    isReady,
    isDragging,
    activeDisplayKey: dragState?.hoveredKey ?? activeKey,
    getItemTextStyle,
  };
}
