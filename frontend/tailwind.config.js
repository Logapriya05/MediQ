/** @type {import('tailwindcss').Config} */
export default {
  content: ['./index.html', './src/**/*.{ts,tsx}'],
  theme: {
    extend: {
      gridTemplateColumns: { auto: 'repeat(auto-fill, minmax(200px, 1fr))' },
      colors: {
        // MediQ theme, taken from the MediQ logo: deep teal + leaf green (replaces Prescripto's #5F6FFF blue)
        primary: { DEFAULT: '#0B5E55', dark: '#084840', light: '#EEF7F2', soft: '#D3EEDF', border: '#A8D8BF' },
        leaf: { DEFAULT: '#22A33A', light: '#A9E07A', dark: '#178035' },
      },
    },
  },
  plugins: [],
}
