import { useCallback, useEffect, useRef, useState } from 'react';

export interface SlidingIndicatorStyle {
  left: number;
  top: number;
  width: number;
  height: number;
  opacity: number;
}

/**
 * Tracks the active item inside a segmented selector and computes
 * smooth GPU-accelerated transform/width coordinates for a sliding pill.
 */
export function useSlidingIndicator(
  activeKey: string,
  deps: readonly unknown[] = [],
  enabled = true
) {
  const containerRef = useRef<HTMLDivElement>(null);
  const itemRefs = useRef<Record<string, HTMLElement | null>>({});
  const [style, setStyle] = useState<SlidingIndicatorStyle>({
    left: 0,
    top: 0,
    width: 0,
    height: 0,
    opacity: 0,
  });
  const [isReady, setIsReady] = useState(false);

  const update = useCallback(() => {
    const el = itemRefs.current[activeKey];
    if (el && containerRef.current) {
      setStyle({
        left: el.offsetLeft,
        top: el.offsetTop,
        width: el.offsetWidth,
        height: el.offsetHeight,
        opacity: 1,
      });
    } else {
      setStyle((prev) => ({ ...prev, opacity: 0 }));
    }
  }, [activeKey]);

  useEffect(() => {
    if (!enabled) {
      setIsReady(false);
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

  const setItemRef = useCallback(
    (key: string) => (el: HTMLElement | null) => {
      itemRefs.current[key] = el;
    },
    []
  );

  return { containerRef, setItemRef, style, isReady };
}
