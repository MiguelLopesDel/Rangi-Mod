package io.github.miguellopesdel.rangi.client;

import io.github.miguellopesdel.rangi.arms.Contact;
import io.github.miguellopesdel.rangi.arms.SpatialContact;
import net.minecraft.world.level.Level;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Reuses loaded-world collision indices for as long as a piece lives, a section rebuilt only when its blocks
 * change; retired pieces do not retain world data.
 */
final class UprootContacts {
    private record Entry(Level level,int sourceSize,SpatialContact.World world) { }
    private static final Map<ClientUproot.Piece,Entry> WORLDS=new WeakHashMap<>();
    static Contact.Solid world(Level level,ClientUproot.Piece piece) {
        Entry previous=WORLDS.get(piece);
        if(previous!=null&&previous.level()==level&&previous.sourceSize()==piece.blocks.size()){previous.world().refresh();return previous.world();}
        SpatialContact.World world=new SpatialContact.World(level,piece.blocks,UprootHands.PRESS);
        WORLDS.put(piece,new Entry(level,piece.blocks.size(),world));return world;
    }
    private UprootContacts() { }
}
