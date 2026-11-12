package io.github.miguellopesdel.rangi.arms.grip;

import io.github.miguellopesdel.rangi.arms.Contact;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class GraspPlannerTest {
    @Test void everyAcceptedHandHasItsOwnActualContactAndClearsTheOccupiedVolume() {
        for(String kind:GraspFixtures.KINDS) {
            var geometry=GraspFixtures.geometry(kind);var plan=GraspPlanner.plan(geometry);
            assertTrue(plan.supported(),kind);assertFalse(plan.hands().isEmpty(),kind);
            for(var hand:plan.hands()) {
                assertTrue(hand.clearance(geometry)>=-.002,kind+" penetration");
                assertTrue(hand.contacts.stream().anyMatch(c->c.finger()<0),kind+" unsupported palm");
                for(var contact:hand.contacts) {
                    assertTrue(contact.gap()>=-.002&&contact.gap()<=.051,kind+" distant contact");
                    assertEquals(0,geometry.gap(contact.anchor().x,contact.anchor().y,contact.anchor().z,0),.002,kind+" anchor in empty space");
                    assertEquals(contact.gap(),contact.point().distanceTo(contact.anchor()),.003,kind+" pad/anchor mismatch");
                    assertEquals(1,contact.normal().length(),1e-8);
                }
            }
        }
    }
    @Test void leafOnlyCanopiesAndHollowFramesAreSupportedFromOccupiedRegionsBelow() {
        for(String kind:List.of("leaves","frame")) {
            var geometry=GraspFixtures.geometry(kind);var plan=GraspPlanner.plan(geometry);
            assertTrue(geometry.gap(0,.5,0,0)>0,"fixture needs a real central void");
            for(var hand:plan.hands()) {
                assertEquals(GraspHand.Role.SUPPORT,hand.role);
                for(var c:hand.contacts)if(c.finger()<0) {
                    assertTrue(c.normal().y<-.99);
                    assertEquals(-.006,c.point().y,.012);
                }
            }
        }
    }
    @Test void aNarrowUprightShapeIsHeldAtTwoDifferentHeightsWithoutABoxTopCage() {
        var plan=GraspPlanner.plan(GraspFixtures.geometry("trunk"));
        assertEquals(2,plan.hands().size());
        assertTrue(Math.abs(plan.hands().get(0).palm.centre().y-plan.hands().get(1).palm.centre().y)>2);
        var left=plan.hands().get(0).contacts.stream().filter(c->c.finger()<0).findFirst().orElseThrow();
        var right=plan.hands().get(1).contacts.stream().filter(c->c.finger()<0).findFirst().orElseThrow();
        assertTrue(left.normal().dot(right.normal())<-.99);
    }
    @Test void occupiedGeometryAndAnchorsSurviveSourceWorldRemoval() {
        var source=new java.util.ArrayList<AABB>();source.add(new AABB(-.5,0,-.5,.5,.5,.5));
        var geometry=new GraspGeometry(source);var plan=GraspPlanner.plan(geometry);source.clear();
        assertTrue(plan.supported());assertFalse(geometry.boxes().isEmpty());
        for(var h:plan.hands())for(var c:h.contacts)assertTrue(geometry.gap(c.anchor().x,c.anchor().y,c.anchor().z,0)<.002);
    }
    @Test void aRoofContactBetweenMeshVerticesIsStillFoundPrecisely() {
        var geometry=new GraspGeometry(List.of(new AABB(-.03,0,-.03,.03,.125,.03)));
        var plan=GraspPlanner.plan(geometry);assertTrue(plan.supported());
        var contacts=plan.hands().get(0).contacts.stream().filter(c->c.finger()<0).toList();
        assertFalse(contacts.isEmpty());for(var c:contacts)assertEquals(.006,c.gap(),1e-7);
    }
    @Test void anEnclosedApproachCannotBeMistakenForAValidGrasp() {
        var g=GraspFixtures.geometry("cube");var p=GraspPlanner.prepare(g);
        Contact.Solid sealed=(x,y,z)->List.of(new AABB(x,y,z,x+1,y+1,z+1));
        var transform=new GraspTransform(new Vec3(0,6,0),0,0,0,1);
        assertTrue(p.holding().hands().stream().noneMatch(h->h.clearOfWorld(sealed,transform)));
        for(var option:p.extractionOptions())assertTrue(option.stream().anyMatch(h->!h.clearOfWorld(sealed,transform)));
    }
    @Test void aFlatGroundApproachHasAContactPreservingAlternativeToHandsUnderTheFloor() {
        Contact.Solid floor=(x,y,z)->y<0?List.of(new AABB(x,y,z,x+1,y+1,z+1)):List.of();
        var origin=new GraspTransform(Vec3.ZERO,0,0,0,1);
        for(String kind:List.of("cube","trunk","house","leaves","frame","slab","stairs","beam")) {
            var prepared=GraspPlanner.prepare(GraspFixtures.geometry(kind));
            boolean available=prepared.holding().hands().stream().allMatch(h->h.clearOfWorld(floor,origin));
            available|=prepared.extractionOptions().stream().anyMatch(option->option.stream().allMatch(h->h.clearOfWorld(floor,origin)));
            assertTrue(available,kind+" cannot extract on flat ground");
        }
    }
    @Test void rigidMotionKeepsEveryPadAndItsAnchorTogether() {
        var geometry=GraspFixtures.geometry("leaves");var plan=GraspPlanner.plan(geometry);
        for(double angle:new double[]{0,.2,Math.PI/2,Math.PI}) {
            var transform=new GraspTransform(new Vec3(15,70,-21),angle,.15,-.2,.75);
            for(var hand:plan.hands())for(var c:hand.contacts) {
                assertEquals(c.point().distanceTo(c.anchor())*.75,transform.point(c.point()).distanceTo(transform.point(c.anchor())),1e-8);
                assertEquals(0,transform.local(transform.point(c.anchor())).distanceTo(c.anchor()),1e-8);
            }
        }
    }
}
