import type { SelectOption } from "./Select";

/** Options for a list of numbers ("1", "3", "5"…), each labelled by `label` (the number itself by default). */
export const numberOptions = (ns: readonly number[], label: (n: number) => string = String): SelectOption[] =>
  ns.map((n) => ({ value: String(n), label: label(n) }));

/** Every IANA time zone the browser knows. */
export const ZONES: string[] = Intl.supportedValuesOf("timeZone");

/**
 * Time zones as options, with `current` first when it isn't in the browser's list (an older zone name), and `league`
 * marked as the league's own.
 */
export const zoneOptions = (current: string, league?: string): SelectOption[] =>
  (ZONES.includes(current) ? ZONES : [current, ...ZONES])
    .map((z) => ({ value: z, label: z.replaceAll("_", " "), hint: z === league ? "league" : undefined }));
