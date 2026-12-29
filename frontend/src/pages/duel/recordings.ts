import type { SoundName } from "./sound";

/**
 * The recorded sounds (YGO-248), in public/sounds/: each plays in place of the made one of the same name. `gain` is
 * the level (at volume 1, before the soft ceiling) that makes it about as loud as the made one was; the files are
 * normalised to a -1 dB peak. Sounds not listed are still made in the browser. Where each came from and its licence:
 * docs/sounds.md, Credits. Picked by Theo with the sound picker (2026-12-24); trims and levels as he set them there,
 * then a few turned down after he played with them (noted on each). YGO-304: levelled against each other, by tier
 * (levels.ts; `npm run sound-levels` measures them): the hit came down 8.5 dB, the quietest ticks up 6 at most, and
 * the three Theo turned down (land, damage, yourTurn) stay where he left them.
 */
export const RECORDED: Partial<Record<SoundName, { file: string; gain: number }>> = {
  draw: { file: "draw.m4a", gain: 1.1020 }, // casino-audio/card-slide-5.ogg
  land: { file: "land.m4a", gain: 0.8209 }, // 8 dB down and low-passed at 2.5 kHz (Theo: hurt his ears); impact-sounds/impactSoft_heavy_000.ogg + sci-fi-sounds/forceField_000.ogg
  spell: { file: "spell.m4a", gain: 1.3741 }, // impact-sounds/impactBell_heavy_000.ogg at 0.8x
  trap: { file: "trap.m4a", gain: 0.1987 }, // freesound_community-synth-bass-drop-impact-14706.mp3
  set: { file: "set.m4a", gain: 1.1036 }, // casino-audio/card-place-2.ogg
  flip: { file: "flip.m4a", gain: 1.0626 }, // rpg-audio/bookFlip3.ogg
  shatter: { file: "shatter.m4a", gain: 0.4667 }, // lordsonny-small-rock-break-194553.mp3
  shuffle: { file: "shuffle.m4a", gain: 0.3238 }, // casino-audio/card-fan-1.ogg
  attack: { file: "attack.m4a", gain: 0.3159 }, // freesound_community-funny-swish-101878.mp3
  hit: { file: "hit.m4a", gain: 0.8460 }, // freesound_community-metal_bash3-46584.mp3
  damage: { file: "damage.m4a", gain: 0.1586 }, // 8 dB down (Theo: too loud, intrusive); freesound_community-turning-down-power-48657.mp3
  gain: { file: "gain.m4a", gain: 0.7129 }, // koiroylers-cheerful-ping-356011.mp3
  negate: { file: "negate.m4a", gain: 0.8606 }, // voxmusic-049-375660 _1_.mp3
  coin: { file: "coin.m4a", gain: 1.9590 }, // freesound_community-coin-flip-shimmer-85750.mp3
  dice: { file: "dice.m4a", gain: 1.1443 }, // casino-audio/dice-throw-1.ogg
  phase: { file: "phase.m4a", gain: 1.0002 }, // ui-audio/click3.ogg
  yourTurn: { file: "yourTurn.m4a", gain: 0.2057 }, // 8 dB down (Theo: too loud, intrusive); squarebun-sliding-notes-synth-intro-316786.mp3
  theirTurn: { file: "theirTurn.m4a", gain: 0.5699 }, // freesound_community-showdown-sting-99978.mp3
  ace: { file: "ace.m4a", gain: 1.1223 }, // chisper-suspense-sting-cellos-641770.mp3
  victory: { file: "victory.m4a", gain: 0.7131 }, // freesound_community-synth-sting-94734.mp3
  defeat: { file: "defeat.m4a", gain: 1.0059 }, // chisper-horror-sting-641761.mp3
};
