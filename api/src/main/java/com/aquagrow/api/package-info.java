/** The farm: ponds, batches, feeding and harvests. Of other modules it may use only their contracts. */
@org.springframework.modulith.ApplicationModule(allowedDependencies = {"warehouse :: contract", "finance :: contract"})
package com.aquagrow.api;
