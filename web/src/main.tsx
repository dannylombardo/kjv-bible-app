import "@fontsource-variable/noto-serif-hebrew";
import "@fontsource-variable/noto-serif";
import "@fontsource-variable/roboto";
import "@fontsource-variable/dancing-script";
import "./styles.css";
import "./theme";
import { render } from "preact";
import { App } from "./app";

render(<App />, document.getElementById("app")!);
if ("serviceWorker" in navigator && import.meta.env.PROD) navigator.serviceWorker.register("./sw.js").catch(() => {});
