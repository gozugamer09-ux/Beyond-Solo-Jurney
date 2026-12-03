package com.beyondsolo.network;

import com.beyondsolo.BeyondSolo;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Server -> client: a skill effect to draw in the world.
 *
 * @param entityId the caster (or, for MARK, the marked creature)
 * @param kind     which effect
 * @param color    RGB tint (usually the skill's colour)
 * @param x        a second point the effect needs (bolt end, dash start, meteor landing...)
 * @param size     radius or length in blocks
 * @param duration how long a lasting effect stays (ticks); 0 for one-off bursts. A few one-off kinds use it to pick a look
 * @param element  the element of the skill that showed it ({@code SkillElement} ordinal), which picks its skin (fire
 *                 burns, water flows, shadow is dark with bright edges...); -1 when it belongs to no skill
 */
public record SkillFxPayload(int entityId, Kind kind, int color, float x, float y, float z, float size, int duration, int element)
        implements CustomPacketPayload {
    /** An effect that belongs to no skill: its skin is guessed from its colour. */
    public SkillFxPayload(int entityId, Kind kind, int color, float x, float y, float z, float size, int duration) {
        this(entityId, kind, color, x, y, z, size, duration, -1);
    }

    public enum Kind {
        /** The magic circle that flares under every cast. */
        CAST,
        /** A crescent of light swept in front of the caster. */
        SLASH,
        /** Afterimages from (x,y,z) to the caster. */
        DASH,
        /** A wave rolling out along the ground. Duration 1 is a quiet ripple without motes, for waves that keep coming. */
        PULSE,
        /** Shock rings at chest height and a flash (war cry, provoke). */
        ROAR,
        /** A ground slam: cracked ring, debris, dust. */
        SLAM,
        /** Vanished at (x,y,z), appeared at the caster. Duration picks the look: 0 smoke and shadow, 1 motes of light. */
        BLINK,
        /** A coloured aura around the caster for a while (buffs). */
        AURA,
        /** A bolt of light from the caster's hand to (x,y,z). */
        BOLT,
        /** A ring rushing out from the caster. Duration picks what it throws: 0 flames, 1 sparks, 2 spray, 3 motes of light, 4 soul fire. */
        NOVA,
        /** A burning star falling onto (x,y,z). */
        METEOR,
        /** A shield bubble around the caster for a while. */
        DOME,
        /** A column of light and rising sparks (heals, cures). */
        HEAL,
        /** A lasting circle on the ground at (x,y,z) (sanctuary, arrow rain). */
        ZONE,
        /** A sigil hovering over the marked creature. */
        MARK,
        /** A streak of light shot from the caster to (x,y,z). */
        SHOT,
        /** Smoke and shadow swallowing the caster. */
        VEIL,
        /**
         * Something rolling along the ground from the caster to (x,y,z), {@code size} wide. Duration picks the look:
         * 0 fire, 1 rock spikes, 2 a charge's wake, 3 a crescent of wind flying at chest height.
         */
        WAVE,
        /** Blades of light circling the caster for {@code duration} ticks. */
        SPIN,
        /** Streaks thrown in a fan from the caster towards (x,y,z). */
        FAN,
        /** A burst at (x,y,z). Duration picks the look: 0 water, 1 an impact. */
        SPLASH,
        /** A whirlwind standing at (x,y,z) for {@code duration} ticks. */
        VORTEX,
        /** A column from the sky onto (x,y,z); duration is the warning before it lands (0 = a lightning strike at once). */
        PILLAR,
        /** A ring of petals thrown out from the caster. */
        BLOSSOM,
        /** Thorns and chains of shadow holding the ground at (x,y,z) for {@code duration} ticks. */
        BIND,
        /** Streaks of light raining onto the circle at (x,y,z) for {@code duration} ticks. */
        RAIN,
        /** The element a creature is carrying: a mote circling it for {@code duration} ticks (entity = the creature). */
        ELEMENT,
        /** An element reaction at (x,y,z); duration is the {@code SkillReaction} ordinal (entity = the creature). */
        REACTION,
        /** A giant blade of light falling onto (x,y,z); size = blade length, duration = ticks until it lands. */
        CLEAVE,
        /** A war banner of light standing at (x,y,z) for {@code duration} ticks; size = the radius it commands. */
        BANNER,
        /** Spectral blades circling the entity at radius {@code size} for {@code duration} ticks. */
        BLADES,
        /** Glowing fissures tearing outwards over the ground from (x,y,z) to radius {@code size}. */
        CRACK,
        /** A fountain bursting up from (x,y,z) to height {@code size}. Duration picks what flies up: 0 embers, 1 the ground itself, 2 motes of light, 3 water, 4 souls. */
        GEYSER,
        /** Shaking ground: rings rolling outwards from (x,y,z) to radius {@code size} for {@code duration} ticks. */
        QUAKE,
        /** A steady beam from the entity to (x,y,z) for {@code duration} ticks; size = its width. */
        BEAM,
        /** A sphere of light hanging at (x,y,z) for {@code duration} ticks; size = its radius. */
        ORB,
        /** A thunderbolt from the sky onto (x,y,z); size = the radius it scorches. */
        THUNDER,
        /** A shield of light held in front of the entity for {@code duration} ticks; size = its radius. */
        SHIELD,
        /** A chain of links from the entity to (x,y,z) for {@code duration} ticks; size = the size of a link. */
        CHAIN,
        /** A hammer of light thrown end over end from the entity to (x,y,z) in {@code duration} ticks; size 1 is hand-sized, big ones are lobbed high. */
        HAMMER,
        /** A thrown shield: a spinning disc from the entity to (x,y,z) in {@code duration} ticks; size = its scale. */
        DISCUS,
        /** A ring of light over the entity's head for {@code duration} ticks; size = its scale. */
        HALO,
        /** Wings of light on the entity's back for {@code duration} ticks; size = their scale. */
        WINGS,
        /** A bubble around the entity for {@code duration} ticks; size = its radius. */
        BUBBLE,
        /** Drops flowing from (x,y,z) into the entity for {@code duration} ticks; size = the size of a drop. */
        STREAM,
        /**
         * Small lights circling the entity for {@code duration} ticks; size = how many. A new one of the same colour
         * replaces the old one, and size 0 only takes it away.
         */
        ORBIT,
        /** A low bank of fog lying around (x,y,z) for {@code duration} ticks; size = its radius. */
        MIST,
        /**
         * An arrow of light shot from the entity to (x,y,z); size = its scale. With a {@code duration} it stays
         * stuck where it landed for that many ticks.
         */
        ARROW,
        /** An arrow of light falling out of the sky onto (x,y,z), landing after {@code duration} ticks; size = its scale. */
        SKYSHOT,
        /** An arrow that curves from over the entity's shoulder onto (x,y,z) in {@code duration} ticks; size = its scale. */
        SEEKER,
        /**
         * A thin sight line from the entity's eye for {@code duration} ticks. Size 0 follows their gaze, size 1
         * holds on (x,y,z), and a negative size only takes the gaze line away.
         */
        SIGHT,
        /** An arrow from the entity to (x,y,z) that drags the wind with it: rings opening down the line; size = their radius. */
        GALE,
        /** Wind spiralling up around the entity for {@code duration} ticks; size = its radius. */
        UPDRAFT,
        /**
         * Arrows of light hovering in a fan behind the entity's shoulders for {@code duration} ticks; size = how
         * many. A new one replaces the old one, and size 0 only takes it away.
         */
        QUIVER,
        /** A wall of rising wind across the caster's facing, centred on (x,y,z), for {@code duration} ticks; size = its width. */
        WINDWALL,
        /**
         * A beast of starlight. Duration is {@code ticks * 10 + species} (see {@link #BEAST_HAWK} and the rest): a
         * hawk stoops from behind the caster onto (x,y,z) in that many ticks, a wolf or a boar runs the way the
         * caster faces to end at (x,y,z), a bear rears at (x,y,z) and comes down on it, a howling wolf sits by the
         * caster that long. Size = its scale.
         */
        BEAST,
        /** Three claw marks torn through the air at (x,y,z); size = their length. */
        CLAW,
        /** Small lights swarming around the entity for {@code duration} ticks; size = how far out they fly. */
        SWARM,
        /**
         * Iron jaws on the ground at (x,y,z); size = their radius. With a {@code duration} they lie open that long.
         * Duration 0 snaps them shut there and takes the open ones at that spot away; size 0 only takes them away.
         */
        TRAP,
        /**
         * A wire between two stakes across the caster's facing, centred on (x,y,z), for {@code duration} ticks;
         * size = its length. Size 0 takes the wire at that spot away.
         */
        WIRE,
        /** A net thrown from the entity onto (x,y,z), lying there for {@code duration} ticks; size = its radius. */
        NET,
        /** A sprung pole standing at (x,y,z) that holds the entity up by a rope for {@code duration} ticks. */
        ROPE,
        /** A storm cloud hanging over (x,y,z) for {@code duration} ticks; size = its radius. */
        CLOUD,
        /** A ball of lightning drifting from the entity to (x,y,z) in {@code duration} ticks; size = its radius. */
        BALL,
        /** Arcs of electricity crawling over the entity, or around (x,y,z) without one, for {@code duration} ticks; size = how far they reach. */
        STATIC,
        /**
         * A hand nobody can see closed round the entity for {@code duration} ticks, a tether of force running to it from
         * the hand of the one holding it (x and y = the holder's entity id: x its high bits, y its low twelve, so floats
         * carry it exactly); size = the grip's radius. A negative size presses the entity down (a pin) instead of lifting
         * it. A new one replaces the old one, and size 0 only takes it away.
         */
        GRASP,
        /**
         * A creature thrown by force. With a {@code duration}: the air tearing round it as it flies, that long at most
         * (size = its width). Duration 0 ends that: it crashes at (x,y,z), size = how hard (0: it only falls).
         */
        HURL,
        /** A wave of raw force rolling out of the caster's hand to (x,y,z); size = how far it reaches. */
        FORCE,
        /**
         * A pool of shadow opening on the ground at (x,y,z), dark shapes sinking into it and rising out of it: the two
         * ends of a trade of places through the dark; size = its radius.
         */
        EXCHANGE,
        /** A knife thrown from the entity's hand, turning over, into (x,y,z) in {@code duration} ticks; size = its scale. */
        KNIFE,
        /**
         * A grappling hook thrown from the entity's hand to (x,y,z) on a chain, biting there (or into the creature there)
         * and held for {@code duration} ticks; size = the size of a link. Size 0 lets go: it is reeled back in.
         */
        GRAPPLE,
        /**
         * With a {@code duration}: an edge held across in front of the entity, that long. Duration 0: the clash of a
         * blow on it at (x,y,z), which also lowers the entity's guard.
         */
        PARRY,
        /** An axe thrown spinning from the entity out to (x,y,z) in {@code duration} ticks, and back to the hand as long again. */
        AXE,
        /** Fetters round the entity snapping, their links flying out, the shock of it running over the ground. */
        BREAK,
        /**
         * A dive: a point of rock under the entity's feet and the air torn behind it, from where it began at (x,y,z),
         * for {@code duration} ticks at most. Size 0 ends it (it landed).
         */
        PLUNGE,
        /** Shards bursting out of (x,y,z); size = how far they fly. Duration 1: steel (armour broken open), 0: the element. */
        SHARDS,
        /**
         * A headsman's frame rising round (x,y,z), facing the entity, its blade dropping to the ground in
         * {@code duration} ticks; size = its height.
         */
        GUILLOTINE,
        /**
         * A blade driven from the entity's hand through the body at (x,y,z) and out the far side; size = how wide the body
         * is. Duration 1: from behind (it comes out darker and harder).
         */
        STAB,
        /** Caltrops thrown from the entity's hand to lie round (x,y,z) for {@code duration} ticks; size = how far round. */
        CALTROPS,
        /** Three quick cuts across the body at (x,y,z), {@code duration} ticks apart; size = how wide it is. */
        CUTS,
        /** A smoke bomb burst at (x,y,z), its cloud standing {@code duration} ticks; size = its radius. */
        SMOKE,
        /**
         * Razor wire from the entity's hand to the creature at (x,y,z), a loop round its middle, pulled tight after
         * {@code duration} ticks; size = how wide the creature is.
         */
        WEB,
        /**
         * Size 1 or more: an arrow from the entity's hand that splits at (x,y,z) after {@code duration} ticks, size - 1 of
         * its pieces flying on with nothing to find. Size 0: a piece, from where it split at (x,y,z) into the entity, in
         * {@code duration} ticks.
         */
        SPLIT,
        /** An arrow with a blunt iron head from the entity's hand into (x,y,z) in {@code duration} ticks. */
        BLUNT,
        /**
         * A row of sharpened stakes up out of the ground through (x,y,z), across the way the entity faces, standing for
         * {@code duration} ticks; size = how far they reach to either side.
         */
        STAKES,
        /**
         * A flare shot from the entity's hand to (x,y,z), burning there until {@code duration} ticks have gone; size = how
         * far its light reaches.
         */
        FLARE,
        /**
         * A ballista bolt from the entity's hand to (x,y,z) in {@code duration} ticks, standing there a moment after.
         * Size 1: it struck a wall.
         */
        BALLISTA,
        /**
         * A spear of ice from the entity's hand to (x,y,z) in {@code duration} ticks. Size 0: it struck there and
         * shatters; more: it went through and on that many blocks into a second; -1: it found nothing and flies on.
         */
        ICICLE,
        /**
         * A boulder rolling from (x,y,z) along yaw {@code size} over the ground for {@code duration} ticks, crumbling where it
         * stops (both sides roll it alike: {@code MageSkills.roll}).
         */
        BOULDER,
        /**
         * Ice sealing the entity for {@code duration} ticks; size = how much of it (1 all of it, less: up its legs). Size 0:
         * the ice breaks now.
         */
        COFFIN,
        /**
         * Size more than 0: a crystal pylon that high rising out of the ground at (x,y,z) and standing {@code duration}
         * ticks. Size 0: a shard it shoots from (x,y,z) into the entity in {@code duration} ticks.
         */
        PYLON,
        /**
         * Size 1 or more: an orb of ice from the entity's hand drifting to (x,y,z), there after {@code size} ticks, bursting
         * after {@code duration}. Size 0: an icicle it throws from (x,y,z) into the entity in {@code duration} ticks.
         */
        FROST,
        /** A flask of holy water thrown from the entity's hand to break on (x,y,z) in {@code duration} ticks; size = its splash. */
        FLASK,
        /** Linen bound round the entity for {@code duration} ticks; size = how wide it is. */
        BANDAGE,
        /** A bronze bell brought down over (x,y,z), tolling three times and standing {@code duration} ticks; size = its mouth's radius. */
        BELL,
        /** Size 1: a seed of life on the entity for {@code duration} ticks. Size 0: it blooms now. */
        SEED,
        /**
         * A censer swung on its chain round the entity, {@code size} out, then its incense hanging where it was swung until
         * {@code duration} ticks have gone.
         */
        CENSER,
        /**
         * A steel gauntlet thrown from the entity's hand at the creature whose id x and y carry (as a {@link #GRASP}'s holder),
         * {@code size} blocks off, striking it in {@code duration} ticks; it then lies where it fell for z ticks.
         */
        GAUNTLET,
        /**
         * Size 1: an iron chain from the entity to the hunter whose id x and y carry, for {@code duration} ticks. Size 0: a
         * blow on that hunter passes along it to the entity. Size -1: it snaps.
         */
        VOW,
        /** A war standard driven into the ground at (x,y,z), standing until {@code duration} ticks have gone; size = the radius it holds. */
        STANDARD,
        /** Two millstones rolling round the entity on their edges, {@code size} out, for {@code duration} ticks. */
        MILLSTONE,
        /**
         * Size 0 or more: an anchor flung from the entity's hand to come down on (x,y,z) in {@code duration} ticks, standing
         * there {@code size} ticks more. Size -1: the chain from the anchor standing at (x,y,z) to the entity moored to it,
         * for {@code duration} ticks.
         */
        ANCHOR,
        /** Size 1: crimson plates over the entity for {@code duration} ticks. Size -1: they burst off it at (x,y,z); -2: broken, harder. */
        MAIL,
        /** A javelin thrown from the ranks behind the entity, coming down on (x,y,z) in {@code duration} ticks and standing there. */
        JAVELIN,
        /**
         * Swords coming down in a ring {@code size} out round (x,y,z) about the entity, standing until {@code duration} ticks
         * have gone, then tearing out of the ground and flying into it one after another.
         */
        SWORDS,
        /**
         * Duration more than 0: the entity seized by the juggernaut whose id x and y carry, swung round them for
         * {@code duration} ticks from {@code size} radians round them, let go at z radians. Duration 0: it crashes down at
         * (x,y,z).
         */
        SWING,
        /** A slab of ground torn up {@code size} before the entity, turned over and brought down on (x,y,z) in {@code duration} ticks. */
        HEAVE,
        /**
         * Size 0 or more: a wire round the entity's throat from the hands of the one whose id x and y carry, for
         * {@code duration} ticks. Size -1: it slips off.
         */
        GARROTE,
        /** A scorpion's tail breaking up out of the ground at (x,y,z) and striking the entity ({@code size} tall) in {@code duration} ticks. */
        STING,
        /** Two war fans thrown from the entity's hands, meeting at (x,y,z) and back in their hands in {@code duration} ticks. */
        TESSEN,
        /**
         * Size 1: irons on the entity, chained to the creature whose id x and y carry, for {@code duration} ticks; size 2:
         * chained to an iron ball at (x,y,z). Size -1: a blow on it jolts down its chain to the one whose id x and y carry.
         * Size 0: its irons come off.
         */
        SHACKLE,
        /**
         * The entity's shadow darkening under it, and in |size| ticks a spike of black glass shooting up out of it to stand
         * for {@code duration} ticks; size more than 0: it lifts the entity on its point.
         */
        IMPALE,
        /**
         * An iron crucible swung out over (x,y,z) by the entity, tipped to pour molten iron on it, and the iron spreading
         * into a pool {@code size} round that stays molten and then crusts over, gone after {@code duration} ticks.
         */
        CRUCIBLE,
        /** An iron anvil falling out of the sky onto (x,y,z) in {@code duration} ticks, standing there {@code size} ticks more. */
        ANVIL,
        /** Jaws of water rising round (x,y,z) from the entity's side, {@code size} across, snapping shut and holding for {@code duration} ticks. */
        JAWS,
        /** A serpent of bone breaking out of the ground before the entity and arcing {@code size} high to dive into (x,y,z) in {@code duration} ticks. */
        WYRM,
        /**
         * Size 1: brass rings and three planets turning round the entity for {@code duration} ticks. Size -1 to -3: that
         * planet flung from its ring at (x,y,z), striking in {@code duration} ticks and swinging back.
         */
        ORRERY,
        /** A crystal prism hanging over (x,y,z) for {@code duration} ticks, splitting sunlight into beams {@code size} long that sweep round it. */
        PRISM,
        /** A mandrake pulled up out of the ground at (x,y,z), screaming out to {@code size} for {@code duration} ticks, then withering. */
        MANDRAKE,
        /** Size 1: an hourglass over the entity, its sand running for {@code duration} ticks. Size -1: it has run out. */
        HOURGLASS,
        /**
         * Size 1: threads from the hand of the one whose id x and y carry to a cross over the entity, and from it to the
         * entity's limbs, for {@code duration} ticks. Size 0: they snap. Size -1: they bite into it and snap at once.
         */
        PUPPET,
        /** A golden wheel rolling from before the entity to (x,y,z) in {@code duration} ticks, then toppling and bursting. */
        SUNWHEEL,
        /** Wooden stocks coming down on the entity in {@code duration} ticks, locked round its neck for {@code size} ticks, then bursting. */
        PILLORY,
        /**
         * Size more than 0: an iron gate {@code size} wide coming down between two stone posts at (x,y,z), square to the
         * line from the entity to it, in {@code duration} ticks, standing a while and hauled back up. Size 0: the gate at
         * (x,y,z) is broken through.
         */
        PORTCULLIS,
        /**
         * Size 1: a paper seal flying from (x,y,z) to the entity in five ticks and staying on it till {@code duration} ticks
         * in. Size 0: a seal on it burns away in a burst at (x,y,z).
         */
        SEAL,
        /**
         * Size 1: a great sword hanging on a chain over the entity for {@code duration} ticks. Size -1: its chain snaps and
         * it falls onto (x,y,z) in {@code duration} ticks, standing there a moment.
         */
        GRIEVANCE,
        /** A giant of stone heaving up out of the ground behind the entity and pounding the ground before it, (x,y,z) last, gone after {@code duration} ticks. */
        GIANT,
        /**
         * Size 1: a repeating crossbow on a tripod set down at (x,y,z), shooting for {@code duration} ticks. Size -1: one of
         * its bolts flying from (x,y,z) to the entity in {@code duration} ticks.
         */
        SENTRY,
        /** A python rising round the entity and coiling tighter round it for {@code duration} ticks. */
        COIL,
        /** A log on ropes, rigged on a frame over (x,y,z) and swinging across the way from the entity to it, gone after {@code duration} ticks. */
        PENDULUM,
        /**
         * Size 1: a kite rising from (x,y,z) on its wire, made fast in the entity, and flying over it for {@code duration}
         * ticks; size 2: gliding over to it from (x,y,z). Size -1: lightning strikes it and runs down the wire. Size 0: its
         * foe is down, and it falls from (x,y,z) ({@code duration} 1: it glides on to another, nothing to show).
         */
        KITE,
        /**
         * Size 1: a great bow drawn over the entity's head for {@code duration} ticks. Size -1: its arrow loosed, flying
         * from before the entity to (x,y,z) in {@code duration} ticks and bursting into a gale.
         */
        GREATBOW
    }

    /** The species a {@link Kind#BEAST} can be. */
    public static final int BEAST_HAWK = 0, BEAST_WOLF = 1, BEAST_BOAR = 2, BEAST_BEAR = 3, BEAST_HOWL = 4;

    public static final Type<SkillFxPayload> TYPE = new Type<>(BeyondSolo.id("skill_fx"));
    public static final StreamCodec<ByteBuf, SkillFxPayload> STREAM_CODEC = StreamCodec.of(
            (buf, p) -> {
                FriendlyByteBuf f = new FriendlyByteBuf(buf);
                f.writeVarInt(p.entityId);
                f.writeVarInt(p.kind.ordinal());
                f.writeInt(p.color);
                f.writeFloat(p.x);
                f.writeFloat(p.y);
                f.writeFloat(p.z);
                f.writeFloat(p.size);
                f.writeVarInt(p.duration);
                f.writeByte(p.element);
            },
            buf -> {
                FriendlyByteBuf f = new FriendlyByteBuf(buf);
                int id = f.readVarInt();
                Kind kind = Kind.values()[Math.floorMod(f.readVarInt(), Kind.values().length)];
                return new SkillFxPayload(id, kind, f.readInt(), f.readFloat(), f.readFloat(), f.readFloat(), f.readFloat(), f.readVarInt(), f.readByte());
            });

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
