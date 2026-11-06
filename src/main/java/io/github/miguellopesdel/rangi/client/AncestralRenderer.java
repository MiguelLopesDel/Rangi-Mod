package io.github.miguellopesdel.rangi.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.miguellopesdel.rangi.germination.AncestralEntity;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.*;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.animal.IronGolem;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

/**
 * Guardians: the golem's articulated geometry in bark skin. The seed's own target is drawn as the
 * seed itself: a great living seed that beats like a heart, waves its tendrils, beats faster and
 * glows as it absorbs, and flinches red when struck.
 */
public final class AncestralRenderer extends IronGolemRenderer {
    public AncestralRenderer(EntityRendererProvider.Context context){super(context);}
    /** Bark skin laid out on the golem's own 128x128 UV map (a 16x16 block texture would be stretched). */
    private static final ResourceLocation BARK=ResourceLocation.fromNamespaceAndPath("rangi","textures/entity/ancestral_guardian.png");
    private static final ResourceLocation SEED=ResourceLocation.fromNamespaceAndPath("rangi","textures/block/ancestral_seed.png");
    private static final ResourceLocation ROOT=ResourceLocation.fromNamespaceAndPath("rangi","textures/block/ancestral_root.png");
    @Override public ResourceLocation getTextureLocation(IronGolem entity){return BARK;}
    @Override public void render(IronGolem entity,float yaw,float partial,PoseStack pose,MultiBufferSource buffers,int light){
        if(entity instanceof AncestralEntity ancestral&&ancestral.avatar()){
            if(ancestral.seed())seed(ancestral,partial,pose,buffers);
            return;
        }
        super.render(entity,yaw,partial,pose,buffers,light);
    }
    @Override protected void scale(IronGolem entity,PoseStack pose,float partial){pose.scale(1.2F,1.2F,1.2F);}

    /** A heartbeat: a strong beat and a softer echo, once a cycle. */
    private static float beat(float phase){
        float a=phase,b=phase-.18F;
        return (float)(Math.exp(-a*a/.0025)+.6*Math.exp(-b*b/.0025));
    }

    private void seed(AncestralEntity seed,float partial,PoseStack pose,MultiBufferSource buffers){
        float time=seed.tickCount+partial,activity=seed.activity();
        float hurt=seed.hurtTime>0?(seed.hurtTime-partial)/10F:0F;
        // the heart beats faster the more it absorbs, and swells with each beat
        float rate=.035F+.06F*activity,phase=(time*rate)%1F;
        float swell=1F+.10F*beat(phase)+.05F*activity-.12F*hurt;
        float glow=.75F+.25F*activity+.25F*beat(phase);
        float r=Math.min(1F,glow),g=Math.min(1F,glow*(1F-.6F*hurt)),b=Math.min(1F,glow*(1F-.6F*hurt));
        pose.pushPose();
        pose.translate(0,-.5,0); // centred on the seed block below its target
        pose.mulPose(com.mojang.math.Axis.YP.rotationDegrees(time*.6F));
        if(hurt>0)pose.translate((seed.getRandom().nextFloat()-.5F)*.08F*hurt,0,(seed.getRandom().nextFloat()-.5F)*.08F*hurt); // it flinches
        VertexConsumer body=buffers.getBuffer(RenderType.entityCutoutNoCull(SEED));
        ellipsoid(pose,body,1.25F*swell,1.7F*swell,1.25F*swell,r,g,b);
        VertexConsumer tendrils=buffers.getBuffer(RenderType.entityCutoutNoCull(ROOT));
        for(int i=0;i<7;i++)tendril(pose,tendrils,i,time,activity,hurt);
        pose.popPose();
    }

    private static void vertex(VertexConsumer v,Matrix4f m,Matrix3f n,float x,float y,float z,float u,float w,float r,float g,float b,float nx,float ny,float nz){
        v.vertex(m,x,y,z).color(r,g,b,1F).uv(u,w).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(LightTexture.FULL_BRIGHT).normal(n,nx,ny,nz).endVertex();
    }

    /** The seed's body: an egg-like ellipsoid, wrapped in its own texture. */
    private static void ellipsoid(PoseStack pose,VertexConsumer v,float rx,float ry,float rz,float r,float g,float b){
        Matrix4f m=pose.last().pose();Matrix3f n=pose.last().normal();
        int lat=12,lon=18;
        for(int i=0;i<lat;i++){
            float t0=Mth.PI*i/lat,t1=Mth.PI*(i+1)/lat;
            for(int j=0;j<lon;j++){
                float p0=Mth.TWO_PI*j/lon,p1=Mth.TWO_PI*(j+1)/lon;
                float[][] c={{t0,p0},{t1,p0},{t1,p1},{t0,p1}};
                for(float[] q:c){
                    float sx=Mth.sin(q[0])*Mth.cos(q[1]),sy=Mth.cos(q[0]),sz=Mth.sin(q[0])*Mth.sin(q[1]);
                    // a little wider below, like a seed
                    float widen=1F+.12F*(-sy);
                    vertex(v,m,n,sx*rx*widen,sy*ry,sz*rz*widen,q[1]/Mth.TWO_PI*2F,q[0]/Mth.PI,r,g,b,sx,sy,sz);
                }
            }
        }
    }

    /** One tendril: a tapering strip curling out of the seed, waving, reaching further as it feeds. */
    private static void tendril(PoseStack pose,VertexConsumer v,int index,float time,float activity,float hurt){
        Matrix4f m=pose.last().pose();Matrix3f n=pose.last().normal();
        float around=Mth.TWO_PI*index/7F,length=2.2F+1.6F*activity-.8F*hurt,segments=10;
        float px=0,py=-.6F+index%3*.6F,pz=0;
        for(int s=0;s<segments;s++){
            float f0=s/segments,f1=(s+1)/segments;
            float[] a=tendrilPoint(around,f0,length,time,index,py),c=tendrilPoint(around,f1,length,time,index,py);
            float w0=.16F*(1-f0)+.02F,w1=.16F*(1-f1)+.02F;
            float sx=-Mth.sin(around),sz=Mth.cos(around);
            vertex(v,m,n,a[0]-sx*w0,a[1],a[2]-sz*w0,0,f0,1,1,1,0,1,0);
            vertex(v,m,n,a[0]+sx*w0,a[1],a[2]+sz*w0,1,f0,1,1,1,0,1,0);
            vertex(v,m,n,c[0]+sx*w1,c[1],c[2]+sz*w1,1,f1,1,1,1,0,1,0);
            vertex(v,m,n,c[0]-sx*w1,c[1],c[2]-sz*w1,0,f1,1,1,1,0,1,0);
        }
    }
    private static float[] tendrilPoint(float around,float f,float length,float time,int index,float startY){
        float reach=1.1F+f*length;
        float wave=Mth.sin(time*.08F+index*1.7F+f*4F)*.5F*f;
        float a=around+wave*.6F;
        return new float[]{Mth.cos(a)*reach,startY+Mth.sin(f*Mth.PI)*.6F-f*f*.9F+wave*.4F,Mth.sin(a)*reach};
    }
}
