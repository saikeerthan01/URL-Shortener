import tailwind from "@tailwindcss/vite";
export default {
  plugins: [tailwind()],
  build: { outDir: "../src/main/resources/static", emptyOutDir: true },
};
