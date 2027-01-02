package buildcraft.gametest;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;

/** Native Fabric registration of the 1.21.1 gameplay parity suite. */
public final class FabricParityGameTests {
    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 40)
    public void abortedNavigationReleasesReservedBlock(GameTestHelper helper) throws Exception {
        buildcraft.gametest.RobotAiRegressionGameTests.abortedNavigationReleasesReservedBlock(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 20)
    public void api2PermissionProviderSeesOwnerAcrossWorldOperationKinds(GameTestHelper helper) throws Exception {
        buildcraft.gametest.PermissionOwnerGameTests.api2PermissionProviderSeesOwnerAcrossWorldOperationKinds(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 200)
    public void apiV2FacadeRulesUsePriorityAndDefensiveCopies(GameTestHelper helper) throws Exception {
        buildcraft.gametest.BuildCraftLogicGameTests.apiV2FacadeRulesUsePriorityAndDefensiveCopies(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 200)
    public void apiV2ItemTransferResultUsesDefensiveCopies(GameTestHelper helper) throws Exception {
        buildcraft.gametest.BuildCraftLogicGameTests.apiV2ItemTransferResultUsesDefensiveCopies(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 20)
    public void automaticFeCompatibilityConfigActuallyGatesAdapters(GameTestHelper helper) throws Exception {
        buildcraft.gametest.FeMjAdversarialGameTests.automaticFeCompatibilityConfigActuallyGatesAdapters(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 20)
    public void autoWorkbenchContainerNeverExposesPhantomFilters(GameTestHelper helper) throws Exception {
        buildcraft.gametest.CriticalGameplayGameTests.autoWorkbenchContainerNeverExposesPhantomFilters(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 700)
    public void blockedFarmerPreservesWorldAndToolWhileAuthorizedFarmCompletes(GameTestHelper helper) throws Exception {
        buildcraft.gametest.SystemRobotFarmWarehouseGameTests.blockedFarmerPreservesWorldAndToolWhileAuthorizedFarmCompletes(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 900)
    public void blockedFloodGatePlacementRetainsPipedWaterUntilObstructionRemoved(GameTestHelper helper) throws Exception {
        buildcraft.gametest.SystemFloodGatePipelineGameTests.blockedFloodGatePlacementRetainsPipedWaterUntilObstructionRemoved(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 1120)
    public void blockedOldResultDelaysNewRecipeWithoutConsumingItsIngredients(GameTestHelper helper) throws Exception {
        buildcraft.gametest.SystemRecipeMutationGameTests.blockedOldResultDelaysNewRecipeWithoutConsumingItsIngredients(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 40)
    public void blockedStraightMovementFailsWithoutTeleporting(GameTestHelper helper) throws Exception {
        buildcraft.gametest.RobotAiRegressionGameTests.blockedStraightMovementFailsWithoutTeleporting(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 20)
    public void blueprintCopyUsesPlacementActorInsteadOfSourceMachineOwner(GameTestHelper helper) throws Exception {
        buildcraft.gametest.PermissionOwnerGameTests.blueprintCopyUsesPlacementActorInsteadOfSourceMachineOwner(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 20)
    public void blueprintPipeDropsLiveStateAndOwner(GameTestHelper helper) throws Exception {
        buildcraft.gametest.BlueprintSecurityGameTests.blueprintPipeDropsLiveStateAndOwner(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 465)
    public void brokenPipeDoesNotDuplicateCargoAndCanBeRebuilt(GameTestHelper helper) throws Exception {
        buildcraft.gametest.SystemTransportGameTests.brokenPipeDoesNotDuplicateCargoAndCanBeRebuilt(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 30)
    public void bufferlessConsumersCreateDemandOnMultipleSides(GameTestHelper helper) throws Exception {
        buildcraft.transport.pipe.flow.PipeForgeEnergyGameTests.bufferlessConsumersCreateDemandOnMultipleSides(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 20)
    public void buildCraftAutomationPlayerUsesPlatformFakePlayer(GameTestHelper helper) throws Exception {
        buildcraft.gametest.PermissionOwnerGameTests.buildCraftAutomationPlayerUsesPlatformFakePlayer(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 450)
    public void builderRequiresActualNeighborSignalWhenModuleInstalled(GameTestHelper helper) throws Exception {
        buildcraft.gametest.RedstoneControlModuleGameTests.builderRequiresActualNeighborSignalWhenModuleInstalled(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 20)
    public void builderResourceReservationRollsBackAfterMidTransactionFailure(GameTestHelper helper) throws Exception {
        buildcraft.gametest.BuildCraftLogicGameTests.builderResourceReservationRollsBackAfterMidTransactionFailure(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 20)
    public void bulkItemTransactorInsertionCarriesRemainderAcrossSlots(GameTestHelper helper) throws Exception {
        buildcraft.gametest.BuildCraftLogicGameTests.bulkItemTransactorInsertionCarriesRemainderAcrossSlots(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 570)
    public void cancellingHalfBuiltTemplateDoesNotPlacePhantomBlocks(GameTestHelper helper) throws Exception {
        buildcraft.gametest.SystemBuilderLifecycleGameTests.cancellingHalfBuiltTemplateDoesNotPlacePhantomBlocks(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 100)
    public void carrierPartiallyDeliversTaggedStockAndRetriesWithoutDuplication(GameTestHelper helper) throws Exception {
        buildcraft.gametest.SystemRobotCargoGameTests.carrierPartiallyDeliversTaggedStockAndRetriesWithoutDuplication(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 20)
    public void chainedAutomaticConvertersPreserveWholeFeAndMjRemainder(GameTestHelper helper) throws Exception {
        buildcraft.gametest.FeMjAdversarialGameTests.chainedAutomaticConvertersPreserveWholeFeAndMjRemainder(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 1050)
    public void changingRecipeDuringDeliveryKeepsBothCommittedOutputs(GameTestHelper helper) throws Exception {
        buildcraft.gametest.SystemRecipeMutationGameTests.changingRecipeDuringDeliveryKeepsBothCommittedOutputs(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 100)
    public void chargedItemVariantsNeverMergeAcrossRobotDelivery(GameTestHelper helper) throws Exception {
        buildcraft.gametest.SystemRobotCargoGameTests.chargedItemVariantsNeverMergeAcrossRobotDelivery(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 320)
    public void clayPipePrefersInventoryOverAnotherValidPipe(GameTestHelper helper) throws Exception {
        buildcraft.gametest.BuildCraftPipeTransportGameTests.clayPipePrefersInventoryOverAnotherValidPipe(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 400)
    public void colouredLineDisconnectsAndRecoversWithoutLosingData(GameTestHelper helper) throws Exception {
        buildcraft.gametest.SystemTransportGameTests.colouredLineDisconnectsAndRecoversWithoutLosingData(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 20)
    public void combustionEngineConsumesBuildCraftFuelContainersOnDirectUse(GameTestHelper helper) throws Exception {
        buildcraft.gametest.BuildCraftLogicGameTests.combustionEngineConsumesBuildCraftFuelContainersOnDirectUse(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 20)
    public void combustionEngineGuiReturnsEmptyBucketForBuildCraftFuel(GameTestHelper helper) throws Exception {
        buildcraft.gametest.BuildCraftLogicGameTests.combustionEngineGuiReturnsEmptyBucketForBuildCraftFuel(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 20)
    public void commonWrenchTagToggleControlsExternalTaggedItemsOnly(GameTestHelper helper) throws Exception {
        buildcraft.gametest.BuildCraftLogicGameTests.commonWrenchTagToggleControlsExternalTaggedItemsOnly(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 1240)
    public void concurrentProductionFluidTransferAndPipeReplacementStayConservative(GameTestHelper helper) throws Exception {
        buildcraft.gametest.SystemMixedFactorySoakGameTests.concurrentProductionFluidTransferAndPipeReplacementStayConservative(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 370)
    public void conflictingActiveGateActionsCommitOnlyFinalPhysicalDirection(GameTestHelper helper) throws Exception {
        buildcraft.gametest.SystemGateAutomationGameTests.conflictingActiveGateActionsCommitOnlyFinalPhysicalDirection(helper);
    }


    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 220)
    public void connectedFluidPipesConserveWaterWhileTicking(GameTestHelper helper) throws Exception {
        buildcraft.transport.pipe.flow.PipeFluidPowerGameTests.connectedFluidPipesConserveWaterWhileTicking(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 30)
    public void converterMachineStateSurvivesPersistenceRoundTrip(GameTestHelper helper) throws Exception {
        buildcraft.gametest.BuildCraftLogicGameTests.converterMachineStateSurvivesPersistenceRoundTrip(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 20)
    public void copiedMachineCannotHydrateStoredResources(GameTestHelper helper) throws Exception {
        buildcraft.gametest.BlueprintSecurityGameTests.copiedMachineCannotHydrateStoredResources(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 20)
    public void createPotionFiltersKeepPotionIdentityWhenCreateIsLoaded(GameTestHelper helper) throws Exception {
        buildcraft.gametest.FluidCompatibilityGameTests.createPotionFiltersKeepPotionIdentityWhenCreateIsLoaded(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 900)
    public void createTankSuppliesBCCEThroughPoweredWoodPipe(GameTestHelper helper) throws Exception {
        buildcraft.gametest.SystemCreateFluidInteropGameTests.createTankSuppliesBCCEThroughPoweredWoodPipe(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 20)
    public void creativeBuilderCancellationDoesNotMintDisplayRequirements(GameTestHelper helper) throws Exception {
        buildcraft.gametest.BuildCraftLogicGameTests.creativeBuilderCancellationDoesNotMintDisplayRequirements(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 20)
    public void creativeEngineLegacyBlockStateRoundTrip(GameTestHelper helper) throws Exception {
        buildcraft.gametest.SavedBlockStateCompatibilityGameTests.creativeEngineLegacyBlockStateRoundTrip(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 100)
    public void defaultMachineStatesDoNotCreateWater(GameTestHelper helper) throws Exception {
        buildcraft.gametest.WaterloggingGameTests.defaultMachineStatesDoNotCreateWater(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 20)
    public void defaultSchematicCannotSubstituteExpensivePlacement(GameTestHelper helper) throws Exception {
        buildcraft.gametest.BlueprintSecurityGameTests.defaultSchematicCannotSubstituteExpensivePlacement(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 20)
    public void defaultSchematicRejectsForgedNeighborUpdateOffsets(GameTestHelper helper) throws Exception {
        buildcraft.gametest.BlueprintSecurityGameTests.defaultSchematicRejectsForgedNeighborUpdateOffsets(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 560)
    public void deniedRobotCannotWithdrawWhileAllowedRobotDeliversChargedStackViaPipes(GameTestHelper helper) throws Exception {
        buildcraft.gametest.SystemOwnerWarehouseGameTests.deniedRobotCannotWithdrawWhileAllowedRobotDeliversChargedStackViaPipes(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 120)
    public void deniedRobotUnloadDoesNotTouchDestinationOrOtherOwnersCargo(GameTestHelper helper) throws Exception {
        buildcraft.gametest.SystemOwnerWarehouseGameTests.deniedRobotUnloadDoesNotTouchDestinationOrOtherOwnersCargo(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 20)
    public void diamondBehaviourNbtRoundTripPreservesEveryFilterSlot(GameTestHelper helper) throws Exception {
        buildcraft.transport.pipe.behaviour.PipeBehaviourGameTests.diamondBehaviourNbtRoundTripPreservesEveryFilterSlot(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 20)
    public void diamondFiltersPreferExactMatchesAndKeepUnfilteredFallback(GameTestHelper helper) throws Exception {
        buildcraft.transport.pipe.behaviour.PipeBehaviourGameTests.diamondFiltersPreferExactMatchesAndKeepUnfilteredFallback(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 20)
    public void diamondFluidFiltersMatchingSidesAndKeepsUnfilteredFallback(GameTestHelper helper) throws Exception {
        buildcraft.transport.pipe.flow.PipeFluidPowerGameTests.diamondFluidFiltersMatchingSidesAndKeepsUnfilteredFallback(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 300)
    public void diamondFullPreferredDestinationFallsBackWithoutLoss(GameTestHelper helper) throws Exception {
        buildcraft.gametest.BuildCraftPipeTransportGameTests.diamondFullPreferredDestinationFallsBackWithoutLoss(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 20)
    public void diamondWeightedSplitUsesFilterStackCountsAndReducesRatio(GameTestHelper helper) throws Exception {
        buildcraft.transport.pipe.behaviour.PipeBehaviourGameTests.diamondWeightedSplitUsesFilterStackCountsAndReducesRatio(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 100)
    public void doubleChestInsertionStartsAtGlobalSlotZeroFromEitherHalf(GameTestHelper helper) throws Exception {
        buildcraft.gametest.BuildCraftPipeTransportGameTests.doubleChestInsertionStartsAtGlobalSlotZeroFromEitherHalf(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 350)
    public void pickerRequiresActiveMatchingGate(GameTestHelper helper) throws Exception {
        buildcraft.gametest.SystemRobotPipeDeliveryGameTests.pickerRequiresActiveMatchingGate(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 350)
    public void extractionRequiresConnectedInventoryAndActiveProvideGate(GameTestHelper helper) throws Exception {
        buildcraft.gametest.SystemRobotPipeDeliveryGameTests.extractionRequiresConnectedInventoryAndActiveProvideGate(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 350)
    public void fluidAcceptanceRequiresActiveGate(GameTestHelper helper) throws Exception {
        buildcraft.gametest.SystemRobotPipeDeliveryGameTests.fluidAcceptanceRequiresActiveGate(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 430)
    public void enchantedChargedToolSurvivesRobotPipeWarehouseHandoffs(GameTestHelper helper) throws Exception {
        buildcraft.gametest.SystemRobotPipeDeliveryGameTests.enchantedChargedToolSurvivesRobotPipeWarehouseHandoffs(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 1950)
    public void enchantedQuarryUsesSilkTouchAndKeepsEnchantmentsOnBreak(GameTestHelper helper) throws Exception {
        buildcraft.gametest.SystemQuarryMiningGameTests.enchantedQuarryUsesSilkTouchAndKeepsEnchantmentsOnBreak(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 20)
    public void energyFluidFamiliesAreFullyRegistered(GameTestHelper helper) throws Exception {
        buildcraft.gametest.BuildCraftGameTests.energyFluidFamiliesAreFullyRegistered(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 1050)
    public void engineStrokeExtractionPausesAndRestartsWithRealRedstone(GameTestHelper helper) throws Exception {
        buildcraft.gametest.SystemEngineExtractionGameTests.engineStrokeExtractionPausesAndRestartsWithRealRedstone(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 100)
    public void everyBuildCraftBlockExceptFluidsExposesWaterlogging(GameTestHelper helper) throws Exception {
        buildcraft.gametest.WaterloggingGameTests.everyBuildCraftBlockExceptFluidsExposesWaterlogging(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 200)
    public void everyShapeHandlesSmallAndNonCubicTemplates(GameTestHelper helper) throws Exception {
        buildcraft.gametest.BuildCraftLogicGameTests.everyShapeHandlesSmallAndNonCubicTemplates(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 45)
    public void everySupportedMachineReturnsExactlyOneInstalledModule(GameTestHelper helper) throws Exception {
        buildcraft.gametest.RedstoneControlModuleGameTests.everySupportedMachineReturnsExactlyOneInstalledModule(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 880)
    public void extractedWaterWaitsAtPoweredFloodGateThenPlacesExactlyOneSource(GameTestHelper helper) throws Exception {
        buildcraft.gametest.SystemFloodGatePipelineGameTests.extractedWaterWaitsAtPoweredFloodGateThenPlacesExactlyOneSource(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 20)
    public void failedGridClearNeverOverwritesTransientItems(GameTestHelper helper) throws Exception {
        buildcraft.gametest.WorkbenchRollbackGameTests.failedGridClearNeverOverwritesTransientItems(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 680)
    public void farmerHoesPlantsHarvestsAndObsidianMovesDropsIntoWarehouse(GameTestHelper helper) throws Exception {
        buildcraft.gametest.SystemRobotFarmWarehouseGameTests.farmerHoesPlantsHarvestsAndObsidianMovesDropsIntoWarehouse(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 40)
    public void farmerPermissionDenialLeavesBlockAndToolIntact(GameTestHelper helper) throws Exception {
        buildcraft.gametest.RobotAiRegressionGameTests.farmerPermissionDenialLeavesBlockAndToolIntact(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 40)
    public void farmerTillsOneBlockWithOneToolUse(GameTestHelper helper) throws Exception {
        buildcraft.gametest.RobotAiRegressionGameTests.farmerTillsOneBlockWithOneToolUse(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 20)
    public void feLimiterModesClampPersistAndDisableTransfer(GameTestHelper helper) throws Exception {
        buildcraft.transport.pipe.flow.PipeForgeEnergyGameTests.feLimiterModesClampPersistAndDisableTransfer(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 30)
    public void feMjConverterRoundTripConservesEnergy(GameTestHelper helper) throws Exception {
        buildcraft.gametest.BuildCraftLogicGameTests.feMjConverterRoundTripConservesEnergy(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 20)
    public void feMjConverterSimulationDoesNotMutateMachineBuffers(GameTestHelper helper) throws Exception {
        buildcraft.gametest.BuildCraftLogicGameTests.feMjConverterSimulationDoesNotMutateMachineBuffers(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 20)
    public void feOverflowRequestsAreSaturatedInsteadOfWrapping(GameTestHelper helper) throws Exception {
        buildcraft.transport.pipe.flow.PipeForgeEnergyGameTests.feOverflowRequestsAreSaturatedInsteadOfWrapping(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 20)
    public void feReceiverRejectsUndemandedEnergyAndPersistsBoundedBuffer(GameTestHelper helper) throws Exception {
        buildcraft.transport.pipe.flow.PipeForgeEnergyGameTests.feReceiverRejectsUndemandedEnergyAndPersistsBoundedBuffer(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 20)
    public void fillerTreatsReplaceableBlocksAsPlacementTargets(GameTestHelper helper) throws Exception {
        buildcraft.gametest.BuildCraftLogicGameTests.fillerTreatsReplaceableBlocksAsPlacementTargets(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 100)
    public void floodGateClosedOutputDoesNotConsumeWater(GameTestHelper helper) throws Exception {
        buildcraft.gametest.FloodGateGameTests.floodGateClosedOutputDoesNotConsumeWater(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 100)
    public void floodGateDoesNotConsumeWaterWhenOutputIsBlocked(GameTestHelper helper) throws Exception {
        buildcraft.gametest.FloodGateGameTests.floodGateDoesNotConsumeWaterWhenOutputIsBlocked(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 120)
    public void floodGatePausesWhenPoweredAndResumesAfterUnpowering(GameTestHelper helper) throws Exception {
        buildcraft.gametest.FloodGateGameTests.floodGatePausesWhenPoweredAndResumesAfterUnpowering(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 100)
    public void floodGatePlacesBucketWaterAndConsumesOneBucket(GameTestHelper helper) throws Exception {
        buildcraft.gametest.FloodGateGameTests.floodGatePlacesBucketWaterAndConsumesOneBucket(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 100)
    public void floodGatePlacesWaterFromFluidHandlerAndConsumesOneBucket(GameTestHelper helper) throws Exception {
        buildcraft.gametest.FloodGateGameTests.floodGatePlacesWaterFromFluidHandlerAndConsumesOneBucket(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 20)
    public void fluidCapabilityReportsTankContentsCapacityAndValidity(GameTestHelper helper) throws Exception {
        buildcraft.transport.pipe.flow.PipeFluidPowerGameTests.fluidCapabilityReportsTankContentsCapacityAndValidity(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 140)
    public void fluidDoesNotEnterSectionTowardDisconnectedColouredPipe(GameTestHelper helper) throws Exception {
        buildcraft.transport.pipe.flow.PipeFluidPowerGameTests.fluidDoesNotEnterSectionTowardDisconnectedColouredPipe(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 20)
    public void fluidForceExtractionHonoursMinMaxAndSimulation(GameTestHelper helper) throws Exception {
        buildcraft.transport.pipe.flow.PipeFluidPowerGameTests.fluidForceExtractionHonoursMinMaxAndSimulation(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 20)
    public void fluidForceInsertionSimulationMixingAndNbtRoundTrip(GameTestHelper helper) throws Exception {
        buildcraft.transport.pipe.flow.PipeFluidPowerGameTests.fluidForceInsertionSimulationMixingAndNbtRoundTrip(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 50)
    public void paintingSettledPipeUpdatesBothSides(GameTestHelper helper) throws Exception {
        buildcraft.transport.pipe.PipeTopologySettleGameTests.paintingSettledPipeUpdatesBothSides(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 20)
    public void petroleumBucketsExposeNativeFluidHandlers(GameTestHelper helper) throws Exception {
        buildcraft.gametest.FluidCompatibilityGameTests.petroleumBucketsExposeNativeFluidHandlers(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 20)
    public void distillerAcceptsOilFromRegisteredBucket(GameTestHelper helper) throws Exception {
        buildcraft.gametest.FluidCompatibilityGameTests.distillerAcceptsOilFromRegisteredBucket(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 20)
    public void classicOilAcceptsAllTemperaturesAndEjectsObsoleteInput(GameTestHelper helper) throws Exception {
        buildcraft.gametest.FluidCompatibilityGameTests.classicOilAcceptsAllTemperaturesAndEjectsObsoleteInput(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 20)
    public void fluidItemServiceResolvesStandardContainersAndRejectsNonFluidItems(GameTestHelper helper) throws Exception {
        buildcraft.gametest.FluidCompatibilityGameTests.fluidItemServiceResolvesStandardContainersAndRejectsNonFluidItems(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 40)
    public void fluidNeighborPermissionIsCheckedSeparatelyFromDock(GameTestHelper helper) throws Exception {
        buildcraft.gametest.RobotAiRegressionGameTests.fluidNeighborPermissionIsCheckedSeparatelyFromDock(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 70)
    public void fluidSmootherSynchronizesVariantChangeWithoutAmountChange(GameTestHelper helper) throws Exception {
        buildcraft.gametest.FluidCompatibilityGameTests.fluidSmootherSynchronizesVariantChangeWithoutAmountChange(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 40)
    public void fluidStationAccessHonorsRobotOwner(GameTestHelper helper) throws Exception {
        buildcraft.gametest.RobotAiRegressionGameTests.fluidStationAccessHonorsRobotOwner(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 20)
    public void fluidVariantRoundTripPreservesNeoForgeComponents(GameTestHelper helper) throws Exception {
        buildcraft.gametest.FluidCompatibilityGameTests.fluidVariantRoundTripPreservesNeoForgeComponents(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 20)
    public void forgedFluidTypeCannotPlaceOrdinaryBlocks(GameTestHelper helper) throws Exception {
        buildcraft.gametest.BlueprintSecurityGameTests.forgedFluidTypeCannotPlaceOrdinaryBlocks(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 100)
    public void frameAndTankRetainWaterWithoutLosingBlockIdentity(GameTestHelper helper) throws Exception {
        buildcraft.gametest.WaterloggingGameTests.frameAndTankRetainWaterWithoutLosingBlockIdentity(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 20)
    public void fullForceExtractionThenRefillDoesNotGhostJamPipe(GameTestHelper helper) throws Exception {
        buildcraft.transport.pipe.flow.PipeFluidPowerGameTests.fullForceExtractionThenRefillDoesNotGhostJamPipe(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 380)
    public void fullItemDataSurvivesThreeRealPipeHandoffs(GameTestHelper helper) throws Exception {
        buildcraft.gametest.SystemTransportGameTests.fullItemDataSurvivesThreeRealPipeHandoffs(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 260)
    public void goldLineRetriesTransientPipeHandoffWithoutDropping(GameTestHelper helper) throws Exception {
        buildcraft.gametest.BuildCraftPipeTransportGameTests.goldLineRetriesTransientPipeHandoffWithoutDropping(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 20)
    public void guideBookItemAndRecipeAreRegistered(GameTestHelper helper) throws Exception {
        buildcraft.gametest.BuildCraftGameTests.guideBookItemAndRecipeAreRegistered(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 200)
    public void hollowHemispheresMatchTheCorrespondingHalfOfAFullSphere(GameTestHelper helper) throws Exception {
        buildcraft.gametest.BuildCraftLogicGameTests.hollowHemispheresMatchTheCorrespondingHalfOfAFullSphere(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 810)
    public void hopperRobotAndPoweredPipeShareChestThroughLiveInventoryMutation(GameTestHelper helper) throws Exception {
        buildcraft.gametest.SystemSharedInventoryGameTests.hopperRobotAndPoweredPipeShareChestThroughLiveInventoryMutation(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 60)
    public void idleBuilderAndQuarryMachineTicksRemainPowerNeutral(GameTestHelper helper) throws Exception {
        buildcraft.gametest.PerformanceSmokeGameTests.idleBuilderAndQuarryMachineTicksRemainPowerNeutral(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 390)
    public void independentParallelLinesPreserveAllCargoState(GameTestHelper helper) throws Exception {
        buildcraft.gametest.SystemTransportGameTests.independentParallelLinesPreserveAllCargoState(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 680)
    public void inFlightCargoRestoresIntoRealPipeAndReachesWarehouseExactlyOnce(GameTestHelper helper) throws Exception {
        buildcraft.gametest.SystemCargoRecoveryGameTests.inFlightCargoRestoresIntoRealPipeAndReachesWarehouseExactlyOnce(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 850)
    public void invalidBlueprintDoesNotDebitMaterialsAndValidReplacementCompletesNormally(GameTestHelper helper) throws Exception {
        buildcraft.gametest.SystemRecipeMutationGameTests.invalidBlueprintDoesNotDebitMaterialsAndValidReplacementCompletesNormally(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 20)
    public void ironPipeEnforcesOutputBounceAndFluidInputDirection(GameTestHelper helper) throws Exception {
        buildcraft.transport.pipe.behaviour.PipeBehaviourGameTests.ironPipeEnforcesOutputBounceAndFluidInputDirection(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 810)
    public void isolatedWaterAndLavaNetworksResumeIndependently(GameTestHelper helper) throws Exception {
        buildcraft.gametest.SystemFluidNetworksGameTests.isolatedWaterAndLavaNetworksResumeIndependently(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 180)
    public void itemInjectionSimulationAndAcceptedCountAreConsistent(GameTestHelper helper) throws Exception {
        buildcraft.gametest.BuildCraftPipeTransportGameTests.itemInjectionSimulationAndAcceptedCountAreConsistent(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 20)
    public void itemTransactorInsertExtractAndSimulation(GameTestHelper helper) throws Exception {
        buildcraft.gametest.BuildCraftLogicGameTests.itemTransactorInsertExtractAndSimulation(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 20)
    public void itemTransactorLimitedInventoryReturnsOverflow(GameTestHelper helper) throws Exception {
        buildcraft.gametest.BuildCraftLogicGameTests.itemTransactorLimitedInventoryReturnsOverflow(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 20)
    public void itemTransactorNbtRoundTrip(GameTestHelper helper) throws Exception {
        buildcraft.gametest.BuildCraftLogicGameTests.itemTransactorNbtRoundTrip(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 20)
    public void itemTransferUsesExecutedSourceAmountWithoutDuplication(GameTestHelper helper) throws Exception {
        buildcraft.gametest.BuildCraftLogicGameTests.itemTransferUsesExecutedSourceAmountWithoutDuplication(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 20)
    public void originalMiningHardnessAndPickaxeTags(GameTestHelper helper) throws Exception {
        buildcraft.gametest.CoreIntegrityGameTests.originalMiningHardnessAndPickaxeTags(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 20)
    public void jsonInlineCopiesAreIndependent(GameTestHelper helper) throws Exception {
        buildcraft.gametest.CoreIntegrityGameTests.jsonInlineCopiesAreIndependent(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 20)
    public void lapisAndDaizuliKeepTheBc8ColourContract(GameTestHelper helper) throws Exception {
        buildcraft.transport.pipe.behaviour.PipeBehaviourGameTests.lapisAndDaizuliKeepTheBc8ColourContract(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 60)
    public void largeGateNetworkStateRoundTripsStayLinear(GameTestHelper helper) throws Exception {
        buildcraft.gametest.PerformanceSmokeGameTests.largeGateNetworkStateRoundTripsStayLinear(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 60)
    public void largeZoneAndChunkStyleRoundTripStaysBounded(GameTestHelper helper) throws Exception {
        buildcraft.gametest.PerformanceSmokeGameTests.largeZoneAndChunkStyleRoundTripStaysBounded(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 20)
    public void legacyFluidStateRoundTrip(GameTestHelper helper) throws Exception {
        buildcraft.gametest.SavedBlockStateCompatibilityGameTests.legacyFluidStateRoundTrip(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 20)
    public void legacyGlassFacadeStateRoundTrip(GameTestHelper helper) throws Exception {
        buildcraft.gametest.SavedBlockStateCompatibilityGameTests.legacyGlassFacadeStateRoundTrip(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 700)
    public void liquidObstructionDoesNotStarveIndependentPlacement(GameTestHelper helper) throws Exception {
        buildcraft.gametest.SystemBuilderLifecycleGameTests.liquidObstructionDoesNotStarveIndependentPlacement(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 1570)
    public void liveFeToMjToFeNetworkRecoversFromBrokenPowerPipe(GameTestHelper helper) throws Exception {
        buildcraft.gametest.SystemEnergyGridGameTests.liveFeToMjToFeNetworkRecoversFromBrokenPowerPipe(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 680)
    public void liveFluidTransportRecoversAfterDestinationBackpressure(GameTestHelper helper) throws Exception {
        buildcraft.transport.pipe.flow.PipeFluidPowerGameTests.liveFluidTransportRecoversAfterDestinationBackpressure(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 1900)
    public void liveQuarryMinesInsideAreaExportsDropsAndSkipsUnbreakables(GameTestHelper helper) throws Exception {
        buildcraft.gametest.SystemQuarryMiningGameTests.liveQuarryMinesInsideAreaExportsDropsAndSkipsUnbreakables(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 2400)
    public void liveQuarryRevisitsReplacedStoneAndKeepsExportLedgerConservative(GameTestHelper helper) throws Exception {
        buildcraft.gametest.SystemQuarryMiningGameTests.liveQuarryRevisitsReplacedStoneAndKeepsExportLedgerConservative(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 20)
    public void machineOwnerIdentitySurvivesPersistenceRoundTrip(GameTestHelper helper) throws Exception {
        buildcraft.gametest.PermissionOwnerGameTests.machineOwnerIdentitySurvivesPersistenceRoundTrip(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 20)
    public void malformedFeAcceptanceCannotCreateMjOrBreakMetadata(GameTestHelper helper) throws Exception {
        buildcraft.gametest.FeMjAdversarialGameTests.malformedFeAcceptanceCannotCreateMjOrBreakMetadata(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 20)
    public void manualInteractionIsNotOwnerLocked(GameTestHelper helper) throws Exception {
        buildcraft.gametest.PermissionOwnerGameTests.manualInteractionIsNotOwnerLocked(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 60)
    public void manyIdleRobotsKeepChargingStateStable(GameTestHelper helper) throws Exception {
        buildcraft.gametest.PerformanceSmokeGameTests.manyIdleRobotsKeepChargingStateStable(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 20)
    public void mergeRequiresEquivalentCargoPathAndCloseArrivalTime(GameTestHelper helper) throws Exception {
        buildcraft.transport.pipe.flow.TravellingItemGameTests.mergeRequiresEquivalentCargoPathAndCloseArrivalTime(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 40)
    public void miningBreaksBlockWithEquippedTool(GameTestHelper helper) throws Exception {
        buildcraft.gametest.RobotAiRegressionGameTests.miningBreaksBlockWithEquippedTool(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 40)
    public void miningPermissionDenialLeavesWorldIntact(GameTestHelper helper) throws Exception {
        buildcraft.gametest.RobotAiRegressionGameTests.miningPermissionDenialLeavesWorldIntact(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 20)
    public void mixedFluidColumnsDoNotMergeThroughEmptyBridgeTank(GameTestHelper helper) throws Exception {
        buildcraft.gametest.GameplayIntegrityGameTests.mixedFluidColumnsDoNotMergeThroughEmptyBridgeTank(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 20)
    public void nbtRoundTripPreservesCargoColourMotionAndTriedSides(GameTestHelper helper) throws Exception {
        buildcraft.transport.pipe.flow.TravellingItemGameTests.nbtRoundTripPreservesCargoColourMotionAndTriedSides(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 430)
    public void nearlyFullDestinationPreservesPartialRemainder(GameTestHelper helper) throws Exception {
        buildcraft.gametest.SystemTransportGameTests.nearlyFullDestinationPreservesPartialRemainder(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 760)
    public void obsidianRecoversAfterLiveDownstreamPipeReplacement(GameTestHelper helper) throws Exception {
        buildcraft.gametest.SystemObsidianPickupGameTests.obsidianRecoversAfterLiveDownstreamPipeReplacement(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 750)
    public void obsidianSucksTwoWorldEntitiesWithoutMixingTheirFullItemState(GameTestHelper helper) throws Exception {
        buildcraft.gametest.SystemObsidianPickupGameTests.obsidianSucksTwoWorldEntitiesWithoutMixingTheirFullItemState(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 120)
    public void occupiedBedHeadNeverGetsOverwritten(GameTestHelper helper) throws Exception {
        buildcraft.gametest.BuilderTwoPartPlacementGameTests.occupiedBedHeadNeverGetsOverwritten(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 100)
    public void oilSourceDoesNotDestroyWater(GameTestHelper helper) throws Exception {
        buildcraft.gametest.BuildCraftGameTests.oilSourceDoesNotDestroyWater(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 310)
    public void openEndedTransportEjectsOneIntactCargoEntity(GameTestHelper helper) throws Exception {
        buildcraft.gametest.SystemTransportGameTests.openEndedTransportEjectsOneIntactCargoEntity(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 20)
    public void oversizedBlueprintAllocationFailsFast(GameTestHelper helper) throws Exception {
        buildcraft.gametest.BlueprintSecurityGameTests.oversizedBlueprintAllocationFailsFast(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 20)
    public void packetBooleansPackAcrossPrimitiveWrites(GameTestHelper helper) throws Exception {
        buildcraft.gametest.BuildCraftLogicGameTests.packetBooleansPackAcrossPrimitiveWrites(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 20)
    public void packetEnumsUseCompactBitEncoding(GameTestHelper helper) throws Exception {
        buildcraft.gametest.BuildCraftLogicGameTests.packetEnumsUseCompactBitEncoding(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 20)
    public void packetFixedBitsRoundTrip(GameTestHelper helper) throws Exception {
        buildcraft.gametest.BuildCraftLogicGameTests.packetFixedBitsRoundTrip(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 20)
    public void packetInvalidBitLengthsAreRejected(GameTestHelper helper) throws Exception {
        buildcraft.gametest.BuildCraftLogicGameTests.packetInvalidBitLengthsAreRejected(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 770)
    public void parallelAutocraftersPreserveRecipeOutputAndIndependentPowerControl(GameTestHelper helper) throws Exception {
        buildcraft.gametest.SystemParallelProductionGameTests.parallelAutocraftersPreserveRecipeOutputAndIndependentPowerControl(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 20)
    public void passiveProviderExtractionUsesDryRunAndNeverOverfillsSection(GameTestHelper helper) throws Exception {
        buildcraft.transport.pipe.flow.PipeFluidPowerGameTests.passiveProviderExtractionUsesDryRunAndNeverOverfillsSection(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 20)
    public void pipeColourCompatibilityIsSymmetric(GameTestHelper helper) throws Exception {
        buildcraft.transport.pipe.behaviour.PipeBehaviourGameTests.pipeColourCompatibilityIsSymmetric(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 1000)
    public void pipedWaterFillsStackedTanksThenCompactsAfterPhysicalDrain(GameTestHelper helper) throws Exception {
        buildcraft.gametest.SystemFluidNetworksGameTests.pipedWaterFillsStackedTanksThenCompactsAfterPhysicalDrain(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 20)
    public void pipeHolderWaterloggingPreservesTheWaterFluidState(GameTestHelper helper) throws Exception {
        buildcraft.gametest.BuildCraftLogicGameTests.pipeHolderWaterloggingPreservesTheWaterFluidState(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 20)
    public void platformProtectionHooksReceiveMachineOwnerForBreakAndPlace(GameTestHelper helper) throws Exception {
        buildcraft.gametest.PermissionOwnerGameTests.platformProtectionHooksReceiveMachineOwnerForBreakAndPlace(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 30)
    public void powerDistributionAbovePipeLimitDoesNotDivideByZero(GameTestHelper helper) throws Exception {
        buildcraft.transport.pipe.flow.PipeFluidPowerGameTests.powerDistributionAbovePipeLimitDoesNotDivideByZero(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 1110)
    public void poweredDiamondNetworkSwitchesFromFullToAvailableDestination(GameTestHelper helper) throws Exception {
        buildcraft.gametest.SystemEngineExtractionGameTests.poweredDiamondNetworkSwitchesFromFullToAvailableDestination(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 1470)
    public void poweredGateSwitchesLiveIronPipeRoutesWhenRedstoneChanges(GameTestHelper helper) throws Exception {
        buildcraft.gametest.SystemGateAutomationGameTests.poweredGateSwitchesLiveIronPipeRoutesWhenRedstoneChanges(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 380)
    public void poweredWoodFluidPipeMovesWaterIntoTankWithoutLoss(GameTestHelper helper) throws Exception {
        buildcraft.transport.pipe.flow.PipeFluidPowerGameTests.poweredWoodFluidPipeMovesWaterIntoTankWithoutLoss(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 20)
    public void powerLimiterModesClampPersistAndDisableTransfer(GameTestHelper helper) throws Exception {
        buildcraft.transport.pipe.flow.PipeFluidPowerGameTests.powerLimiterModesClampPersistAndDisableTransfer(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 20)
    public void powerPipeBuffersSurviveNbtRoundTrip(GameTestHelper helper) throws Exception {
        buildcraft.transport.pipe.flow.PipeFluidPowerGameTests.powerPipeBuffersSurviveNbtRoundTrip(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 30)
    public void powerReceiverSimulationAndDistributionAreConservative(GameTestHelper helper) throws Exception {
        buildcraft.transport.pipe.flow.PipeFluidPowerGameTests.powerReceiverSimulationAndDistributionAreConservative(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 40)
    public void powerTraversesNonReceiverPipeAndReachesSink(GameTestHelper helper) throws Exception {
        buildcraft.transport.pipe.flow.PipeFluidPowerGameTests.powerTraversesNonReceiverPipeAndReachesSink(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 40)
    public void pumpContinuesOilWhenWaterReplacesIntake(GameTestHelper helper) throws Exception {
        buildcraft.gametest.BuildCraftLogicGameTests.pumpContinuesOilWhenWaterReplacesIntake(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 40)
    public void pumpDoesNotScanThroughStone(GameTestHelper helper) throws Exception {
        buildcraft.gametest.BuildCraftLogicGameTests.pumpDoesNotScanThroughStone(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 3100)
    public void pumpOnQuarryDrainsBlockingLavaAndResumesMining(GameTestHelper helper) throws Exception {
        buildcraft.gametest.SystemQuarryPumpGameTests.pumpOnQuarryDrainsBlockingLavaAndResumesMining(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 40)
    public void pumpPreservesDetectedInfiniteWaterSource(GameTestHelper helper) throws Exception {
        buildcraft.gametest.BuildCraftLogicGameTests.pumpPreservesDetectedInfiniteWaterSource(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 40)
    public void pumpPrioritizesOilButDoesNotMixLiquids(GameTestHelper helper) throws Exception {
        buildcraft.gametest.BuildCraftLogicGameTests.pumpPrioritizesOilButDoesNotMixLiquids(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 40)
    public void pumpScansThroughWaterToOilBelow(GameTestHelper helper) throws Exception {
        buildcraft.gametest.BuildCraftLogicGameTests.pumpScansThroughWaterToOilBelow(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 40)
    public void pumpSelectsWaterOnlyAfterAllNonWaterCandidates(GameTestHelper helper) throws Exception {
        buildcraft.gametest.BuildCraftLogicGameTests.pumpSelectsWaterOnlyAfterAllNonWaterCandidates(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 20)
    public void quarryCancelledTaskRefundsExactWithdrawnPower(GameTestHelper helper) throws Exception {
        buildcraft.gametest.BuildCraftLogicGameTests.quarryCancelledTaskRefundsExactWithdrawnPower(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 20)
    public void quarryFluidTraversalMatchesBc8ViscosityRules(GameTestHelper helper) throws Exception {
        buildcraft.gametest.BuildCraftLogicGameTests.quarryFluidTraversalMatchesBc8ViscosityRules(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 20)
    public void quarryFramePlannerReplacesFluidsAndExcavatesSolidObstacles(GameTestHelper helper) throws Exception {
        buildcraft.gametest.BuildCraftLogicGameTests.quarryFramePlannerReplacesFluidsAndExcavatesSolidObstacles(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 1160)
    public void realPumpFeedsDisabledFloodGateThenResumesWithOneWaterSource(GameTestHelper helper) throws Exception {
        buildcraft.gametest.SystemPumpToFloodGateGameTests.realPumpFeedsDisabledFloodGateThenResumesWithOneWaterSource(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 710)
    public void redstoneGateCyclesEmzuliPresetsAndRemovalExpiresExtraction(GameTestHelper helper) throws Exception {
        buildcraft.gametest.SystemEmzuliAutomationGameTests.redstoneGateCyclesEmzuliPresetsAndRemovalExpiresExtraction(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 20)
    public void relatedGateActionVariantsTargetOneSetting(GameTestHelper helper) throws Exception {
        buildcraft.gametest.CoreIntegrityGameTests.relatedGateActionVariantsTargetOneSetting(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 180)
    public void replacingEndRestoresChainWithoutTouchingMiddleOrStart(GameTestHelper helper) throws Exception {
        buildcraft.gametest.HeatExchangerReassemblyGameTests.replacingEndRestoresChainWithoutTouchingMiddleOrStart(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 550)
    public void replacingGateDuringActiveTransitClearsOldActionAndPreservesCargo(GameTestHelper helper) throws Exception {
        buildcraft.gametest.SystemGateAutomationGameTests.replacingGateDuringActiveTransitClearsOldActionAndPreservesCargo(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 180)
    public void replacingMiddleRestoresChainWithoutTouchingItsEnds(GameTestHelper helper) throws Exception {
        buildcraft.gametest.HeatExchangerReassemblyGameTests.replacingMiddleRestoresChainWithoutTouchingItsEnds(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 180)
    public void replacingStartRestoresChainWithoutTouchingMiddleOrEnd(GameTestHelper helper) throws Exception {
        buildcraft.gametest.HeatExchangerReassemblyGameTests.replacingStartRestoresChainWithoutTouchingMiddleOrEnd(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 730)
    public void requesterChangedWhileParcelTravelsRejectsStaleOrderWithoutLoss(GameTestHelper helper) throws Exception {
        buildcraft.gametest.SystemRequesterPipeGameTests.requesterChangedWhileParcelTravelsRejectsStaleOrderWithoutLoss(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 780)
    public void requesterRejectsSameItemWithWrongCustomChargeThenAcceptsMatchingVariant(GameTestHelper helper) throws Exception {
        buildcraft.gametest.SystemRequesterPipeGameTests.requesterRejectsSameItemWithWrongCustomChargeThenAcceptsMatchingVariant(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 740)
    public void requesterRobotPipelineCompletesStaggeredTaggedOrder(GameTestHelper helper) throws Exception {
        buildcraft.gametest.SystemRequesterPipeGameTests.requesterRobotPipelineCompletesStaggeredTaggedOrder(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 650)
    public void requesterSeparateOrdersDoNotMergeDistinctRobotParcels(GameTestHelper helper) throws Exception {
        buildcraft.gametest.SystemRequesterPipeGameTests.requesterSeparateOrdersDoNotMergeDistinctRobotParcels(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 20)
    public void robotDismantleRequiresOwnership(GameTestHelper helper) throws Exception {
        buildcraft.gametest.PermissionOwnerGameTests.robotDismantleRequiresOwnership(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 20)
    public void robotOwnerIdentitySurvivesPersistenceAndFeedsApi2Actor(GameTestHelper helper) throws Exception {
        buildcraft.gametest.PermissionOwnerGameTests.robotOwnerIdentitySurvivesPersistenceAndFeedsApi2Actor(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 570)
    public void robotRetriesBusyPipeWithDistinctChargedStackVariants(GameTestHelper helper) throws Exception {
        buildcraft.gametest.SystemRobotPipeDeliveryGameTests.robotRetriesBusyPipeWithDistinctChargedStackVariants(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 100)
    public void robotTransfersDamagedEnergyBearingWeaponAcrossStations(GameTestHelper helper) throws Exception {
        buildcraft.gametest.SystemRobotCargoGameTests.robotTransfersDamagedEnergyBearingWeaponAcrossStations(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 380)
    public void sandstoneDoesNotLeakCargoIntoAdjacentInventory(GameTestHelper helper) throws Exception {
        buildcraft.gametest.SystemTransportGameTests.sandstoneDoesNotLeakCargoIntoAdjacentInventory(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 1100)
    public void saturatedCreateTankUnblocksWithoutFluidLoss(GameTestHelper helper) throws Exception {
        buildcraft.gametest.SystemCreateFluidInteropGameTests.saturatedCreateTankUnblocksWithoutFluidLoss(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 430)
    public void savedRobotCargoPreservesFullItemStateThroughPipeDelivery(GameTestHelper helper) throws Exception {
        buildcraft.gametest.SystemCargoRecoveryGameTests.savedRobotCargoPreservesFullItemStateThroughPipeDelivery(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 960)
    public void savedTankRestoredIntoWorldStillAcceptsFuturePipedFluidWithoutDuplication(GameTestHelper helper) throws Exception {
        buildcraft.gametest.SystemTankRestoreGameTests.savedTankRestoredIntoWorldStillAcceptsFuturePipedFluidWithoutDuplication(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 20)
    public void schematicLeavesBecomePersistentAfterSerializationRoundTrip(GameTestHelper helper) throws Exception {
        buildcraft.gametest.BuildCraftLogicGameTests.schematicLeavesBecomePersistentAfterSerializationRoundTrip(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 20)
    public void schematicPlacementHonoursVanillaCanSurvive(GameTestHelper helper) throws Exception {
        buildcraft.gametest.BuildCraftLogicGameTests.schematicPlacementHonoursVanillaCanSurvive(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 60)
    public void settledPipeRowIsNotRescannedWhenANeighbourSaves(GameTestHelper helper) throws Exception {
        buildcraft.transport.pipe.PipeTopologySettleGameTests.settledPipeRowIsNotRescannedWhenANeighbourSaves(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 50)
    public void settledPipeStillConnectsAndDisconnects(GameTestHelper helper) throws Exception {
        buildcraft.transport.pipe.PipeTopologySettleGameTests.settledPipeStillConnectsAndDisconnects(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 180)
    public void shorteningFourSectionsRetainsValidThreeSectionStructure(GameTestHelper helper) throws Exception {
        buildcraft.gametest.HeatExchangerReassemblyGameTests.shorteningFourSectionsRetainsValidThreeSectionStructure(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 20)
    public void snapshotBuilderIgnoresMissingBuildingInfo(GameTestHelper helper) throws Exception {
        buildcraft.gametest.BuildCraftLogicGameTests.snapshotBuilderIgnoresMissingBuildingInfo(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 490)
    public void sortedNetworkRecoversAfterBackpressure(GameTestHelper helper) throws Exception {
        buildcraft.gametest.SystemTransportGameTests.sortedNetworkRecoversAfterBackpressure(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 850)
    public void starvedTemplateBuilderResumesFromRealWoodenPipeMaterialDelivery(GameTestHelper helper) throws Exception {
        buildcraft.gametest.SystemBuilderLifecycleGameTests.starvedTemplateBuilderResumesFromRealWoodenPipeMaterialDelivery(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 40)
    public void stationsOnTheSameBlockReserveIndependently(GameTestHelper helper) throws Exception {
        buildcraft.gametest.RobotAiRegressionGameTests.stationsOnTheSameBlockReserveIndependently(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 360)
    public void straightItemLineConservesTaggedCargo(GameTestHelper helper) throws Exception {
        buildcraft.gametest.BuildCraftPipeTransportGameTests.straightItemLineConservesTaggedCargo(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 40)
    public void straightMovementClampsTheFinalStep(GameTestHelper helper) throws Exception {
        buildcraft.gametest.RobotAiRegressionGameTests.straightMovementClampsTheFinalStep(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 20)
    public void stripesBlockPlacementReportsRejectedUseOnAsFailure(GameTestHelper helper) throws Exception {
        buildcraft.gametest.GameplayIntegrityGameTests.stripesBlockPlacementReportsRejectedUseOnAsFailure(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 20)
    public void stripesEntityInteractCommitsConsumingServerResult(GameTestHelper helper) throws Exception {
        buildcraft.gametest.CriticalGameplayGameTests.stripesEntityInteractCommitsConsumingServerResult(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 40)
    public void stripesPassDoesNotCommitAHandlerWorkingStack(GameTestHelper helper) throws Exception {
        buildcraft.gametest.RobotAiRegressionGameTests.stripesPassDoesNotCommitAHandlerWorkingStack(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 40)
    public void successfulNavigationHandsReservationToBoard(GameTestHelper helper) throws Exception {
        buildcraft.gametest.RobotAiRegressionGameTests.successfulNavigationHandsReservationToBoard(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 40)
    public void sugarCaneAdapterHarvestsOnlyGrowthAboveTheBase(GameTestHelper helper) throws Exception {
        buildcraft.gametest.BuildCraftLogicGameTests.sugarCaneAdapterHarvestsOnlyGrowthAboveTheBase(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 20)
    public void supportedMjPerFeRatiosRemainConservative(GameTestHelper helper) throws Exception {
        buildcraft.gametest.FeMjAdversarialGameTests.supportedMjPerFeRatiosRemainConservative(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 20)
    public void tankBlockEntityAcceptsAndSimulatesFluid(GameTestHelper helper) throws Exception {
        buildcraft.gametest.BuildCraftGameTests.tankBlockEntityAcceptsAndSimulatesFluid(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 20)
    public void tankColumnBalanceCompactsMultipleSourcesInOnePass(GameTestHelper helper) throws Exception {
        buildcraft.gametest.FluidCompatibilityGameTests.tankColumnBalanceCompactsMultipleSourcesInOnePass(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 20)
    public void tankColumnInitialServerTickCompactsLoadedContents(GameTestHelper helper) throws Exception {
        buildcraft.gametest.FluidCompatibilityGameTests.tankColumnInitialServerTickCompactsLoadedContents(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 170)
    public void tankColumnTransitionsFromIsolatedVariantsToMergedWater(GameTestHelper helper) throws Exception {
        buildcraft.gametest.GameplayIntegrityGameTests.tankColumnTransitionsFromIsolatedVariantsToMergedWater(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 20)
    public void tankManagerFillSpillsAndDrainCombines(GameTestHelper helper) throws Exception {
        buildcraft.gametest.BuildCraftLogicGameTests.tankManagerFillSpillsAndDrainCombines(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 20)
    public void tankManagerForgeViewReportsContentsAndCapacity(GameTestHelper helper) throws Exception {
        buildcraft.gametest.BuildCraftLogicGameTests.tankManagerForgeViewReportsContentsAndCapacity(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 20)
    public void tankManagerSimulationAndNbtRoundTrip(GameTestHelper helper) throws Exception {
        buildcraft.gametest.BuildCraftLogicGameTests.tankManagerSimulationAndNbtRoundTrip(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 20)
    public void tankMenuSynchronizesWholeColumnState(GameTestHelper helper) throws Exception {
        buildcraft.gametest.FluidCompatibilityGameTests.tankMenuSynchronizesWholeColumnState(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 60)
    public void thousandPipeStateRoundTripsStayIdleAndBounded(GameTestHelper helper) throws Exception {
        buildcraft.gametest.PerformanceSmokeGameTests.thousandPipeStateRoundTripsStayIdleAndBounded(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 480)
    public void timerDrivenGateReorientsLiveItemNetworkWithoutManualGateTicks(GameTestHelper helper) throws Exception {
        buildcraft.gametest.SystemGateAutomationGameTests.timerDrivenGateReorientsLiveItemNetworkWithoutManualGateTicks(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 20)
    public void toolMatcherGroupsToolsByAction(GameTestHelper helper) throws Exception {
        buildcraft.gametest.BuildCraftLogicGameTests.toolMatcherGroupsToolsByAction(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 1120)
    public void twoPipedFluidVariantsStayIsolatedAfterTankColumnBridgeInserted(GameTestHelper helper) throws Exception {
        buildcraft.gametest.SystemFluidReconfigurationGameTests.twoPipedFluidVariantsStayIsolatedAfterTankColumnBridgeInserted(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 1470)
    public void twoRealMjDynamoConsumersSharePowerAndSurvivorContinuesWhenPeerRemoved(GameTestHelper helper) throws Exception {
        buildcraft.gametest.SystemEnergyGridGameTests.twoRealMjDynamoConsumersSharePowerAndSurvivorContinuesWhenPeerRemoved(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 120)
    public void twoWhiteBedsConsumeExactlyTwoItemsAndPlaceFourBlocks(GameTestHelper helper) throws Exception {
        buildcraft.gametest.BuilderTwoPartPlacementGameTests.twoWhiteBedsConsumeExactlyTwoItemsAndPlaceFourBlocks(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 850)
    public void twoWoodenExtractorsCompeteForOneTaggedWarehouseWithoutDuplication(GameTestHelper helper) throws Exception {
        buildcraft.gametest.SystemSharedInventoryGameTests.twoWoodenExtractorsCompeteForOneTaggedWarehouseWithoutDuplication(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 20)
    public void unavailableBlueprintElementsRoundTripLosslessly(GameTestHelper helper) throws Exception {
        buildcraft.gametest.CoreIntegrityGameTests.unavailableBlueprintElementsRoundTripLosslessly(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 760)
    public void unbreakableTemplateCellDoesNotStarveIndependentPlacement(GameTestHelper helper) throws Exception {
        buildcraft.gametest.SystemBuilderLifecycleGameTests.unbreakableTemplateCellDoesNotStarveIndependentPlacement(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 40)
    public void unchangedScanDoesNotQueueBehaviourPacket(GameTestHelper helper) throws Exception {
        buildcraft.transport.pipe.PipeTopologySettleGameTests.unchangedScanDoesNotQueueBehaviourPacket(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 40)
    public void unloadedRobotRetainsAndReclaimsItsWorkLease(GameTestHelper helper) throws Exception {
        buildcraft.gametest.RobotAiRegressionGameTests.unloadedRobotRetainsAndReclaimsItsWorkLease(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 2540)
    public void unpoweredQuarryPausesThenMinesAfterRefuelWithoutDuplicateDrops(GameTestHelper helper) throws Exception {
        buildcraft.gametest.SystemQuarryMiningGameTests.unpoweredQuarryPausesThenMinesAfterRefuelWithoutDuplicateDrops(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 430)
    public void voidBranchDisposesOnlyFilteredItemAndPreservesOtherCargo(GameTestHelper helper) throws Exception {
        buildcraft.gametest.SystemTransportGameTests.voidBranchDisposesOnlyFilteredItemAndPreservesOtherCargo(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 1020)
    public void waterloggedColouredPipeNetworkRecoversWithoutInventingWater(GameTestHelper helper) throws Exception {
        buildcraft.gametest.SystemFluidReconfigurationGameTests.waterloggedColouredPipeNetworkRecoversWithoutInventingWater(helper);
    }

    @GameTest(template = "buildcraftlib:empty3x3x3", timeoutTicks = 20)
    public void waxedCopperBlocksAreValidFacades(GameTestHelper helper) throws Exception {
        buildcraft.gametest.WaxedCopperFacadeGameTests.waxedCopperBlocksAreValidFacades(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 20)
    public void woodDiamondRoundRobinSkipsMissingFilterItems(GameTestHelper helper) throws Exception {
        buildcraft.transport.pipe.behaviour.PipeBehaviourGameTests.woodDiamondRoundRobinSkipsMissingFilterItems(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 20)
    public void woodenFeExtractionUsesSimulationAndNeverOverfills(GameTestHelper helper) throws Exception {
        buildcraft.transport.pipe.flow.PipeForgeEnergyGameTests.woodenFeExtractionUsesSimulationAndNeverOverfills(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 570)
    public void workbenchCraftsAndPoweredWoodPipeExportsIntoRealWarehouse(GameTestHelper helper) throws Exception {
        buildcraft.gametest.SystemAutocraftingGameTests.workbenchCraftsAndPoweredWoodPipeExportsIntoRealWarehouse(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 510)
    public void worldTemplateBuilderStarvesThenResumesWithoutFreeBlocks(GameTestHelper helper) throws Exception {
        buildcraft.gametest.SystemBuilderLifecycleGameTests.worldTemplateBuilderStarvesThenResumesWithoutFreeBlocks(helper);
    }


    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 100)
    public void taggedConverterGearsInstallAndProvideRatedOutput(GameTestHelper helper) throws Exception {
        buildcraft.gametest.ConverterGearTagGameTests.taggedConverterGearsInstallAndProvideRatedOutput(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 100)
    public void requesterGhostSlotClickPersistsTemplate(GameTestHelper helper) throws Exception {
        buildcraft.gametest.RequesterMenuGameTests.requesterGhostSlotClickPersistsTemplate(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 40)
    public void replacerEditsNamedPipeBlueprint(GameTestHelper helper) throws Exception {
        buildcraft.gametest.ReplacerHeaderGameTests.replacerEditsNamedPipeBlueprint(helper);
    }

    @GameTest(template = "buildcraftlib:empty7x3x7", timeoutTicks = 40)
    public void replacerRecoversPreviouslyBrokenPipeBlueprint(GameTestHelper helper) throws Exception {
        buildcraft.gametest.ReplacerHeaderGameTests.replacerRecoversPreviouslyBrokenPipeBlueprint(helper);
    }

}
