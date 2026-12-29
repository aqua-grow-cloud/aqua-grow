/** The farm: ponds, batches, feeding and harvests. Of other modules it may use only the warehouse's contract. */
@org.springframework.modulith.ApplicationModule(allowedDependencies = "warehouse :: contract")
package com.aquagrow.api;
