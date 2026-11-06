package io.github.miguellopesdel.rangi.client;

import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import org.junit.jupiter.api.Test;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.util.Deque;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

/** Exercise actual model transforms without an OpenGL context or a running client. */
class BodyDivisionPoseTest {
    private static Object view() throws Exception {
        Class<?> type=Class.forName(ClientBodyDivision.class.getName()+"$View");Constructor<?> c=type.getDeclaredConstructor(UUID.class,float.class);c.setAccessible(true);return c.newInstance(UUID.randomUUID(),10F);
    }
    @SuppressWarnings("unchecked") private static void begin(Object view,float amount) throws Exception {
        Class<?> frame=Class.forName(ClientBodyDivision.class.getName()+"$Frame");Constructor<?> c=frame.getDeclaredConstructors()[0];c.setAccessible(true);
        Field stack=ClientBodyDivision.class.getDeclaredField("FRAMES");stack.setAccessible(true);((Deque<Object>)stack.get(null)).push(c.newInstance(view,amount));
    }
    private static HumanoidModel<?> humanoid(){ModelPart root=LayerDefinition.create(HumanoidModel.createMesh(CubeDeformation.NONE,0),64,64).bakeRoot();return new HumanoidModel<>(root);}
    @Test void anatomicalPartsSeparateAndTheSharedModelIsRestoredAfterDrawing() throws Exception {
        var model=humanoid();float headY=model.head.y,rightX=model.rightArm.x,leftX=model.leftArm.x,legY=model.leftLeg.y;
        begin(view(),1);
        try {
            ClientBodyDivision.pose(model);
            assertTrue(model.head.y<headY);assertTrue(model.rightArm.x<rightX);assertTrue(model.leftArm.x>leftX);assertTrue(model.leftLeg.y<legY,"Separated feet sank into the floor");
            assertEquals(0,model.body.y,.0001);
            float apart=model.leftArm.x;ClientBodyDivision.pose(model);assertEquals(apart,model.leftArm.x,.0001,"Applying a frame twice accumulated separation");
        } finally {ClientBodyDivision.end();}
        assertEquals(headY,model.head.y);assertEquals(rightX,model.rightArm.x);assertEquals(leftX,model.leftArm.x);assertEquals(legY,model.leftLeg.y);
    }
    @Test void playerClothingFollowsItsLimbAndArmourCopiesTheSameSeparatedPose() throws Exception {
        var model=new PlayerModel<>(LayerDefinition.create(PlayerModel.createMesh(CubeDeformation.NONE,false),64,64).bakeRoot(),false);
        var armour=humanoid();begin(view(),1);
        try {
            ClientBodyDivision.pose(model);
            assertEquals(model.rightArm.x,model.rightSleeve.x,.0001);assertEquals(model.leftArm.x,model.leftSleeve.x,.0001);
            assertEquals(model.rightLeg.y,model.rightPants.y,.0001);assertEquals(model.leftLeg.y,model.leftPants.y,.0001);
            assertEquals(model.head.y,model.hat.y,.0001);
            model.copyPropertiesTo((HumanoidModel)armour);
            assertEquals(model.rightArm.x,armour.rightArm.x,.0001);assertEquals(model.head.y,armour.head.y,.0001);
        }finally {ClientBodyDivision.end();}
    }
    @Test void animationCannotMoveTheFrozenPoseAndDifferentTargetsDoNotShareIt() throws Exception {
        var model=humanoid();Object first=view(),second=view();model.leftArm.xRot=.3F;
        begin(first,1);try{ClientBodyDivision.pose(model);}finally{ClientBodyDivision.end();}
        model.leftArm.xRot=-.8F;begin(second,1);try{ClientBodyDivision.pose(model);assertEquals(-.8F,model.leftArm.xRot,.0001);}finally{ClientBodyDivision.end();}
        model.leftArm.xRot=1.2F;begin(first,.5F);try{ClientBodyDivision.pose(model);assertEquals(.3F,model.leftArm.xRot,.0001);}finally{ClientBodyDivision.end();}
        assertEquals(1.2F,model.leftArm.xRot,.0001,"Render cleanup leaked the frozen pose into the next entity");
    }
}
