import { expect, test as base, type Page } from "@playwright/test";

/** Every test also fails on a script error, and never reaches other sites. */
const test = base.extend({
  page: async ({ page }, use) => {
    const errors: string[] = [];
    page.on("pageerror", (e) => errors.push(e.message));
    await page.route((u) => u.hostname !== "localhost" && u.protocol.startsWith("http"), (r) => r.abort());
    await use(page);
    expect(errors).toEqual([]);
  },
});
const verse = (page: Page, id: number) => page.locator(`.sheet-pages [data-v="${id}"], .stage [data-v="${id}"], .page-text [data-v="${id}"]`).filter({ visible: true }).first();
const read = async (page: Page, at: string) => { await page.goto("#/read/" + at); await expect(page.locator(".stage.ready")).toBeVisible(); };
const chapterShown = (page: Page) => page.locator(".chapter-pick");

test("every screen opens and fits the window", async ({ page }) => {
  test.slow();
  const screens = ["", "study", "books", "search", "style", "fonts", "skyline", "concordance", "concordance?word=charity", "lexicon", "strongs/G0026", "xrefs/43003016", "dictionary", "dictionary?word=charity",
    "words/43/3/16", "compare?book=54&chapter=3&verse=16", "defense", "changes", "saved", "notes", "note", "plans", "plan-new", "timeline", "journeys", "map", "ask", "about"];
  await page.goto("");
  for (const s of screens) {
    await page.evaluate((h) => { location.hash = "#/" + h; }, s);
    await expect(page.locator("main h1, main h2, main b").filter({ visible: true }).first(), s).toBeVisible();
    await expect(page.getByText("Could not load"), s).toHaveCount(0);
    expect(await page.evaluate(() => document.documentElement.scrollWidth - innerWidth), `${s || "home"} is too wide`).toBeLessThanOrEqual(1);
  }
});

test("the book turns its pages", async ({ page }) => {
  await read(page, "43/1");
  await expect(chapterShown(page)).toContainText("John 1");
  await expect(verse(page, 43001001)).toContainText("In the beginning was the Word");
  for (let i = 0; i < 12 && !(await chapterShown(page).textContent())!.includes("John 2"); i++) {
    await page.keyboard.press("ArrowRight");
    await page.waitForTimeout(1100);
  }
  await expect(chapterShown(page)).toContainText("John 2");
  await expect(page).toHaveURL(/read\/43\/2/);
});

test("a tapped verse can be highlighted, bookmarked and noted", async ({ page }) => {
  await read(page, "43/3/16");
  await verse(page, 43003016).click();
  const bar = page.getByRole("toolbar", { name: "Actions for John 3:16" });
  await bar.getByRole("button", { name: "Highlight green" }).click();
  await expect(bar).toHaveCount(0);
  await expect(verse(page, 43003016)).toHaveClass(/lit/);
  await verse(page, 43003016).click();
  await bar.getByRole("button", { name: "Bookmark" }).click();
  await expect(page.locator(".bm").first()).toBeVisible();
  await verse(page, 43003016).click();
  await bar.getByRole("button", { name: "Note" }).click();
  await page.locator("textarea").fill("The gospel in one verse");
  await page.getByRole("button", { name: "Done" }).click();
  await page.goto("#/notes");
  await expect(page.getByText("The gospel in one verse")).toBeVisible();
  await page.reload();
  await expect(page.getByText("The gospel in one verse")).toBeVisible();
  await page.goto("#/saved");
  await expect(page.locator("main")).toContainText("For God so loved the world");
});

test("search finds words, phrases and references", async ({ page }) => {
  await page.goto("#/search");
  const box = page.getByRole("searchbox").or(page.locator("main input")).first();
  await box.fill('"in the beginning"');
  await expect(page.locator("main")).toContainText("Genesis 1:1");
  await box.fill("rom 8:28");
  await box.press("Enter");
  await expect(page).toHaveURL(/read\/45\/8\/28/);
  await expect(chapterShown(page)).toContainText("Romans 8");
});

test("turning 3D off leaves a flat site that still reads", async ({ page }) => {
  await page.goto("#/style");
  await page.getByText("3D scenes and motion").click();
  await expect(page.locator("html")).toHaveClass(/flat/);
  await page.getByText("Turning book").click();
  await page.goto("#/read/19/23");
  await expect(verse(page, 19023001)).toContainText("is my shepherd");
  await page.getByRole("button", { name: "Next chapter" }).click();
  await expect(chapterShown(page)).toContainText("Psalm");
  await expect(page).toHaveURL(/read\/19\/24/);
  await page.goto("#/books");
  await expect(page.getByRole("button", { name: "Genesis", exact: true })).toBeVisible();
  await page.goto("#/");
  await expect(page.locator("main canvas")).toHaveCount(0);
});

test("a reading plan keeps its progress", async ({ page }) => {
  await page.goto("#/plans");
  await page.getByRole("button", { name: /Start|Gospels|New Testament/ }).first().click();
  await expect(page.locator("main")).toContainText(/day/i);
});

test("the atlas shows a chapter's places and finds others", async ({ page }) => {
  await page.goto("#/map?book=44&chapter=16");
  await expect(page.getByText("15 places mentioned")).toBeVisible();
  await page.locator(".place-tile", { hasText: "Derbe" }).click();
  await expect(page.locator(".map-card h2")).toHaveText("Derbe");
  await page.getByLabel("Search Bible places").fill("bethle");
  await page.locator(".suggest button", { hasText: "Bethlehem" }).first().click();
  await expect(page.locator(".map-card h2")).toContainText("Bethlehem");
  await page.getByRole("button", { name: "All verses" }).click();
  await expect(page.locator(".place-verses button").first()).toBeVisible();
});

test("a journey plays through its stops", async ({ page }) => {
  await page.goto("#/journeys");
  await page.getByRole("button", { name: "Follow the journey" }).click();
  await expect(page.locator(".stop-strip .on")).toContainText("1", { timeout: 8000 });
  await expect(page.locator(".stop-strip .on i")).toHaveText("2", { timeout: 12_000 });
  await page.getByRole("button", { name: "Pause" }).click();
  await page.locator(".journey-field button.grow").click();
  await page.getByRole("dialog").getByRole("button").nth(3).click();
  await expect(page.getByRole("button", { name: "Follow the journey" })).toBeVisible();
});

test("ask looks things up without the AI model", async ({ page }) => {
  await page.goto("#/ask");
  await page.getByLabel("Your question").fill("Where is Bethlehem?");
  await page.getByLabel("Your question").press("Enter");
  await expect(page.locator(".answer")).toContainText("Bethlehem");
  await page.locator(".answer .chip", { hasText: "Bethlehem" }).first().click();
  await expect(page.locator(".map-card h2")).toContainText("Bethlehem");
});

test("a backup brings everything back", async ({ page }) => {
  await page.goto("#/note");
  await page.locator("textarea").fill("Keep this");
  await page.getByRole("button", { name: "Done" }).click();
  await page.goto("#/about");
  const [file] = await Promise.all([page.waitForEvent("download"), page.getByRole("button", { name: "Save a backup" }).click()]);
  const path = await file.path();
  await page.evaluate(() => localStorage.clear());
  await page.reload();
  await page.locator("input[type=file]").setInputFiles(path);
  await expect(page.getByText("Backup restored")).toBeVisible();
  await page.goto("#/notes");
  await expect(page.getByText("Keep this")).toBeVisible();
});

test.describe("without WebGL", () => {
  test("the site still works", async ({ page }) => {
    await page.addInitScript(() => {
      const get = HTMLCanvasElement.prototype.getContext;
      HTMLCanvasElement.prototype.getContext = function (this: HTMLCanvasElement, kind: string, ...rest: unknown[]) { return kind.startsWith("webgl") ? null : get.call(this, kind as "2d", ...(rest as [])); } as typeof get;
    });
    await page.goto("");
    await expect(page.locator("main")).toContainText(/verse of the day/i);
    await page.goto("#/books");
    await expect(page.getByRole("button", { name: "John", exact: true })).toBeVisible();
    await page.goto("#/map?book=44&chapter=16");
    await expect(page.getByText("15 places mentioned")).toBeVisible();
    await page.locator(".place-tile", { hasText: "Derbe" }).click();
    await expect(page.locator(".map-card h2")).toHaveText("Derbe");
  });
});

base.describe("with no connection", () => {
  base.use({ serviceWorkers: "allow" });
  base("the whole Bible works once it is saved", async ({ page, context }) => {
    base.setTimeout(120_000);
    await page.goto("#/about");
    await page.evaluate(() => navigator.serviceWorker.ready);
    await page.getByRole("button", { name: "Save everything" }).click();
    await expect(page.getByRole("button", { name: "Remove the saved copy" })).toBeVisible({ timeout: 90_000 });
    await context.setOffline(true);
    await page.goto("#/read/31/1");
    await page.reload();
    await expect(verse(page, 31001001)).toContainText("The vision of Obadiah");
    await page.goto("#/dictionary?word=grace");
    await expect(page.locator("main")).toContainText("Favor");
    await page.goto("#/timeline");
    await expect(page.locator("canvas").first()).toBeVisible();
  });
});
