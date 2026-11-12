package io.github.miguellopesdel.rangi.arms.grip;
import net.minecraft.world.phys.AABB;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class TriangleContactTest {
    @Test void anObstacleInsideATriangleIsDetectedEvenWhenAllVerticesAreOutside() {
        var box=new AABB(-.1,-.1,-.1,.1,.1,.1);
        assertTrue(TriangleContact.intersects(box,-2,0,-2,2,0,-2,0,0,2));
        assertFalse(TriangleContact.intersects(box,-2,1,-2,2,1,-2,0,1,2));
    }
    @Test void aSeparatedDiagonalTriangleDoesNotCollideJustBecauseItsBoundsOverlap() {
        var box=new AABB(-.1,-.1,-.1,.1,.1,.1);
        assertFalse(TriangleContact.intersects(box,.5,0,0,0,.5,0,0,0,.5));
    }
}
