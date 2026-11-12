package io.github.miguellopesdel.rangi.network;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.util.function.Supplier;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

/**
 * A whole mountain taken by someone's arms: where it was taken, and its columns as the server found them
 * (each its place about that column and its lowest and highest block, packed small and squeezed: a
 * mountain's millions of blocks are not sent, they are already in the clients' worlds; only which of
 * them, so that every client draws the very mountain the server tears out).
 */
public record UprootMountainPacket(int owner, BlockPos at, int[] columns) {
    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(owner);
        buf.writeBlockPos(at);
        byte[] packed = pack(at, columns);
        buf.writeVarInt(columns.length / 4);
        buf.writeByteArray(packed);
    }

    public static UprootMountainPacket decode(FriendlyByteBuf buf) {
        int owner = buf.readVarInt();
        BlockPos at = buf.readBlockPos();
        int count = buf.readVarInt();
        byte[] packed = buf.readByteArray(4 << 20);
        return new UprootMountainPacket(owner, at, unpack(at, count, packed));
    }

    /** Four shorts a column (its place about the aimed column, its lowest and highest block), squeezed. */
    static byte[] pack(BlockPos at, int[] columns) {
        ByteBuffer raw = ByteBuffer.allocate(columns.length * 2);
        for (int c = 0; c + 3 < columns.length; c += 4) {
            raw.putShort((short) (columns[c] - at.getX()));
            raw.putShort((short) (columns[c + 1] - at.getZ()));
            raw.putShort((short) columns[c + 2]);
            raw.putShort((short) columns[c + 3]);
        }
        Deflater deflater = new Deflater(Deflater.BEST_SPEED);
        deflater.setInput(raw.array(), 0, raw.position());
        deflater.finish();
        ByteArrayOutputStream out = new ByteArrayOutputStream(raw.position() / 4 + 64);
        byte[] chunk = new byte[1 << 16];
        while (!deflater.finished()) out.write(chunk, 0, deflater.deflate(chunk));
        deflater.end();
        return out.toByteArray();
    }

    static int[] unpack(BlockPos at, int count, byte[] packed) {
        byte[] raw = new byte[count * 8];
        Inflater inflater = new Inflater();
        inflater.setInput(packed);
        try {
            int done = 0;
            while (done < raw.length && !inflater.finished()) done += inflater.inflate(raw, done, raw.length - done);
        } catch (DataFormatException broken) {
            return new int[0];
        } finally {
            inflater.end();
        }
        ByteBuffer in = ByteBuffer.wrap(raw);
        int[] columns = new int[count * 4];
        for (int c = 0; c < columns.length; c += 4) {
            columns[c] = at.getX() + in.getShort();
            columns[c + 1] = at.getZ() + in.getShort();
            columns[c + 2] = in.getShort();
            columns[c + 3] = in.getShort();
        }
        return columns;
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> io.github.miguellopesdel.rangi.client.ClientUproot.acceptMountain(this));
    }
}
