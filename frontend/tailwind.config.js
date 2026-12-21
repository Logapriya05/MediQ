/** @type {import('tailwindcss').Config} */
export default {
  content: ['./index.html', './src/**/*.{ts,tsx}'],
  theme: {
    extend: {
      gridTemplateColumns: { auto: 'repeat(auto-fill, minmax(200px, 1fr))' },
      colors: {
        // MediQ green theme (replaces Prescripto's #5F6FFF blue)
        primary: { DEFAULT: '#059669', dark: '#047857', light: '#ECFDF5', soft: '#D1FAE5', border: '#A7F3D0' },
      },
    },
  },
  plugins: [],
}
