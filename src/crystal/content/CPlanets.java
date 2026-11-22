package crystal.content;

import arc.graphics.Color;
import crystal.CVars;
import crystal.content.blocks.CStroage;
import crystal.graphics.CPal;
import crystal.graphics.g3d.RingMesh2;
import crystal.map.planet.GreenPlanetGenerator;
import crystal.map.planet.LxPlanetGenerator;
import crystal.type.SaturnPlanet;
import crystal.type.heaven.Galaxy;
import crystal.type.heaven.Galaxy.GalaxyStyle;
import mindustry.content.Planets;
import mindustry.game.Team;
import mindustry.graphics.g3d.HexMesh;
import mindustry.graphics.g3d.HexSkyMesh;
import mindustry.graphics.g3d.MultiMesh;
import mindustry.graphics.g3d.NoiseMesh;
import mindustry.graphics.g3d.PlanetGrid;
import mindustry.graphics.g3d.SunMesh;
import mindustry.maps.planet.TantrosPlanetGenerator;
import mindustry.type.Planet;
import mindustry.type.Sector;

public class CPlanets {
  public static Planet csun;
  public static Planet lx;
  public static Galaxy milkyWay;

  public static void load() {
    int sectorSize = 3;
    csun = new Planet("scsun", null, 9.5f) {
      {
        grid = PlanetGrid.create(sectorSize);
        sectors.ensureCapacity(grid.tiles.length);
        for (int i = 0; i < grid.tiles.length; i++) {
          sectors.add(new Sector(this, grid.tiles[i]));
        }
        sectorApproxRadius = sectors.first().tile.v.dst(sectors.first().tile.corners[0].v);
        this.bloom = true;
        this.accessible = false;
        sectorSeed = 2048;

        this.meshLoader = () -> new SunMesh(
            this, 4,
            5, 0.3, 1.7, 1.2, 1,
            1.1f,
            Color.valueOf("#CB5DA8"),
            Color.valueOf("#DAB9E8"),
            Color.valueOf("#EAC3EF"),
            Color.valueOf("#DB5FB5"),
            Color.valueOf("#634E87"),
            Color.valueOf("#D489C4"));
      }
    };

    CPlanets.lx = new SaturnPlanet("lx", csun, 3f, 3) {
      {
        // 不要放大到只剩行星表面：极限近距离下小行星带会落到相机视野外。
        minZoom = 0.25f;
        maxZoom = 5f; // 最近视角
        loadPlanetData = true;
        generator = new TantrosPlanetGenerator() {
          @Override
          public boolean allowLanding(Sector sector) {
            if (CVars.debug)
              return true;
            return false;
          }
        };
        // generator = new GreenPlanetGenerator();
        // generator = new LxPlanetGenerator();
        meshLoader = () -> new HexMesh(this, 6);
        cloudMeshLoader = () -> new MultiMesh(
            new HexSkyMesh(this, 11, 0.15f, 0.13f, 5, new Color().set(Color.valueOf("#ffffff")).mul(0.9f).a(0.75f), 2,
                0.45f, 0.9f,
                0.38f),
            new HexSkyMesh(this, 11, 0.15f, 0.13f, 5, new Color().set(CPal.light_blue1).mul(0.9f).a(0.75f), 2,
                0.45f, 0.9f,
                0.38f),
            new HexSkyMesh(this, 1, 0.6f, 0.16f, 5, Color.white.cpy().lerp(CPal.blue1, 0.55f).a(0.75f), 2,
                0.45f, 1f,
                0.41f));
        cloudMeshLoader = () -> new MultiMesh();
        defaultCore = CStroage.core1Block;
        launchCapacityMultiplier = 0.7f;
        sectorSeed = 8888;
        allowWaves = true;
        orbitRadius = 60;
        // 宇宙背景由本项目自行渲染；关闭原生轨道线，避免贯穿视野的灰色长线。
        drawOrbit = false;
        allowLegacyLaunchPads = true;
        allowSectorInvasion = true;
        allowLaunchSchematics = true;
        enemyCoreSpawnReplace = true;
        allowLaunchLoadout = true;
        prebuildBase = false;
        ruleSetter = r -> {
          r.waveTeam = Team.crux;
          r.placeRangeCheck = true;
          r.hideSpawns = false;
        };
        showRtsAIRule = true;
        iconColor = Color.valueOf("#D2F0FFFF");
        atmosphereColor = Color.valueOf("#75F7F7FF");
        atmosphereRadIn = 0.08f;
        atmosphereRadOut = 0.2f;
        startSector = 0;
        alwaysUnlocked = true;
        bloom = true;
        campaignRuleDefaults.hideSpawns = false;
        updateLighting = true;
        allowSelfSectorLaunch = true;
        landCloudColor = Color.valueOf("#CB5DA8").cpy().a(0.5f);
      }
    };
    /*
     * milkyWay = new Galaxy("milky-way", null, 10f) {
     * {
     * grid = PlanetGrid.create(sectorSize);
     * sectors.ensureCapacity(grid.tiles.length);
     * for (int i = 0; i < grid.tiles.length; i++) {
     * sectors.add(new Sector(this, grid.tiles[i]));
     * }
     * alwaysUnlocked = true;
     * accessible = true;
     * }
     * };
     * milkyWay.setStyle(GalaxyStyle.artistic);
     */
  }
}
