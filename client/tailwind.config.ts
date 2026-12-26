import type { Config } from "tailwindcss";

export default {
  darkMode: "class",
  content: ["./index.html", "./src/**/*.{js,ts,jsx,tsx}"],
  theme: {
    extend: {
      colors: {
        // Semantic Neutral Surface & Ink System (backed by CSS variables in index.css)
        canvas: "var(--bg-canvas)",
        surface: {
          DEFAULT: "var(--bg-surface)",
          subtle: "var(--bg-subtle)",
          control: "var(--bg-control)",
          "icon-btn": "var(--bg-icon-btn)",
          hover: "var(--bg-hover)",
          active: "var(--bg-active)",
        },
        divider: "var(--border-divider)",
        "card-rim": "var(--card-rim)",
        "border-strong": "var(--border-strong)",
        ink: {
          primary: "var(--text-primary)",
          secondary: "var(--text-secondary)",
          muted: "var(--text-muted)",
        },
        accent: {
          DEFAULT: "var(--accent)",
          text: "var(--accent-text)",
          soft: "var(--accent-soft)",
          hover: "var(--accent-hover)",
          fg: "var(--on-accent)",
        },
        // Locked Brand Palette (from cherry-icon.svg)
        cherry: {
          flesh: "#FF5252",
          DEFAULT: "#FF5252",
          50: "#FFF5F5",
          100: "#FFE8E8",
          200: "#FFCCCC",
          300: "#FFA3A3",
          400: "#FF7070",
          500: "#FF5252",
          600: "#E03E3E",
          700: "#CB2328",
          800: "#990F14",
          900: "#6B0508",
          blush: "#FFCCCC",
          "blush-50": "#FFF9F9",
          "blush-100": "#FFECEC",
          leaf: "#89D66D",
          "leaf-50": "#F5FCF2",
          "leaf-100": "#E6F8DF",
          "leaf-600": "#6FBA53",
          "leaf-700": "#54983C",
        },
        routine: {
          DEFAULT: "var(--tier-routine)",
          subtle: "rgba(126, 34, 206, 0.10)",
          text: "var(--tier-routine)",
        },
        must: {
          DEFAULT: "var(--tier-must)",
          subtle: "rgba(203, 35, 40, 0.10)",
          text: "var(--tier-must)",
        },
        should: {
          DEFAULT: "var(--tier-should)",
          subtle: "rgba(194, 65, 12, 0.10)",
          text: "var(--tier-should-active)",
        },
        stone: {
          750: "#34322e",
          850: "#1f1e1b",
        },
      },
      fontFamily: {
        sans: [
          '"Host Grotesk"',
          "ui-sans-serif",
          "system-ui",
          "-apple-system",
          "BlinkMacSystemFont",
          "sans-serif",
        ],
        display: ['"Newsreader"', "Georgia", "serif"],
        heading: ['"Host Grotesk"', "sans-serif"],
        mono: ['"Host Grotesk"', "ui-sans-serif", "system-ui", "sans-serif"],
      },
      fontSize: {
        "2xs": ["0.6875rem", { lineHeight: "0.8125rem", letterSpacing: "0.01em" }], // 11px minimum micro label
      },
      borderRadius: {
        sm: "6px",
        md: "10px",
        lg: "20px",
        xl: "28px",
        full: "9999px",
        capsule: "9999px",
      },
      boxShadow: {
        card: "var(--shadow-card)",
        chip: "var(--shadow-chip)",
        overlay: "var(--shadow-overlay)",
        soft: "var(--shadow-card)",
      },
      keyframes: {
        "fade-in": {
          from: { opacity: "0" },
          to: { opacity: "1" },
        },
        "scale-in": {
          from: { opacity: "0", transform: "scale(0.97)" },
          to: { opacity: "1", transform: "scale(1)" },
        },
        "slide-up": {
          from: { opacity: "0", transform: "translateY(8px)" },
          to: { opacity: "1", transform: "translateY(0)" },
        },
        "pulse-subtle": {
          "0%, 100%": { opacity: "1" },
          "50%": { opacity: "0.6" },
        },
      },
      animation: {
        "fade-in": "fade-in 0.15s ease-out",
        "scale-in": "scale-in 0.18s cubic-bezier(0.16, 1, 0.3, 1)",
        "slide-up": "slide-up 0.18s ease-out",
        "pulse-subtle": "pulse-subtle 2s cubic-bezier(0.4, 0, 0.6, 1) infinite",
      },
    },
  },
  plugins: [],
} satisfies Config;
