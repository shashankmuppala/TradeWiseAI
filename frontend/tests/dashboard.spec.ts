import { expect, test } from "@playwright/test";

async function signIn(page: import("@playwright/test").Page, query: string) {
  await page.goto(`/${query}`);
  await page.getByLabel("Username").fill("owner");
  await page.getByLabel("Password").fill("sample-password");
  await page.getByRole("button", { name: "Sign in" }).click();
  await expect(page.getByRole("heading", { name: "Market" })).toBeVisible();
}

test("walks the sample dashboard", async ({ page }) => {
  await signIn(page, "?fixture=sample");
  await expect(page.getByRole("heading", { name: "NIFTY 50" })).toBeVisible();
  await expect(page.getByRole("heading", { name: "NIFTY BANK" })).toBeVisible();
  await expect(page.getByText("Strategy not yet validated")).toBeVisible();
  await expect(page.getByText("does not place orders")).toBeVisible();

  await page.getByRole("link", { name: "Opportunities" }).click();
  await page.getByRole("link", { name: "RELIANCE" }).click();
  await expect(page.getByText("Entry 1250.00")).toBeVisible();
  await page.getByRole("button", { name: "Focus latest bar" }).click();
  await expect(page.getByTestId("selected-close")).toContainText("Selected close");

  await page.getByRole("link", { name: "Opportunities" }).click();
  await page.getByRole("link", { name: "Long-term" }).click();
  await page.getByRole("link", { name: "TCS" }).click();
  await expect(page.getByText("Entry 4100.00")).toBeVisible();
  await expect(page.getByText("Fundamentals: UNAVAILABLE")).toBeVisible();

  await page.getByRole("link", { name: "History" }).click();
  await page.getByRole("link", { name: "RELIANCE" }).click();
  await expect(page.getByText("Size 62")).toBeVisible();

  await page.getByRole("link", { name: "Backtests" }).click();
  await page.getByRole("button", { name: "Run swing backtest" }).click();
  await expect(page.getByTestId("job-feed")).toContainText("DONE");
  await page.getByRole("link", { name: "SWING" }).first().click();
  await expect(page.getByText("SURVIVORSHIP_BIAS")).toBeVisible();

  await page.getByRole("link", { name: "Data" }).click();
  await expect(page.getByText("LOGIN_DISABLED")).toBeVisible();
  await page.getByRole("button", { name: "Log out" }).click();
  await expect(page.getByRole("button", { name: "Sign in" })).toBeVisible();
});

test("shows empty, stale, and loading states", async ({ page }) => {
  await signIn(page, "?fixture=empty");
  await expect(page.getByText("Market-wide NO TRADE")).toBeVisible();
  await page.getByRole("link", { name: "Opportunities" }).click();
  await expect(page.getByText("No opportunities")).toBeVisible();

  await page.goto("/?fixture=error");
  await page.getByLabel("Username").fill("owner");
  await page.getByLabel("Password").fill("sample-password");
  await page.getByRole("button", { name: "Sign in" }).click();
  await expect(page.getByText("Provider unavailable")).toBeVisible();
  await expect(page.getByText("Data is stale")).toBeVisible();
  await page.getByRole("link", { name: "Data" }).click();
  await expect(page.getByText("DATA_STALE")).toBeVisible();

  await page.goto("/?fixture=sample&delay=600");
  await page.getByLabel("Username").fill("owner");
  await page.getByLabel("Password").fill("sample-password");
  await page.getByRole("button", { name: "Sign in" }).click();
  await expect(page.getByText("Loading…")).toBeVisible();
  await expect(page.getByRole("heading", { name: "Market" })).toBeVisible();
});
